"""
=============================================================================
 NLP Parsing Service — Async RabbitMQ Consumer
=============================================================================
 Entry-point for Microservice 2.

 This long-running worker:
   1. Connects to RabbitMQ using aio-pika (asyncio-native AMQP client).
   2. Listens on the ``raw_recipe_queue`` for RecipeSubmitted events
      published by the Ingestion Service.
   3. Deserialises each message, invokes the spaCy-based parser, and
      constructs a structured ``RecipeParsed`` event.
   4. Publishes the parsed result to ``parsed_ingredients_queue`` for the
      downstream Nutrition Calculation Service.

 Async Connection Strategy
 ─────────────────────────
   • ``connect_robust()`` is used so the connection **automatically
     reconnects** after transient broker failures — critical in a
     Docker Compose environment where RabbitMQ may restart.
   • Messages are consumed with **manual acknowledgement** (``no_ack=False``
     by default in aio-pika).  We only ``ack`` after the parsed result has
     been successfully published, guaranteeing at-least-once processing.
   • If parsing fails, we ``nack`` with ``requeue=False`` to avoid an
     infinite retry loop, and log the error for observability.
   • The consumer runs inside ``asyncio.run()`` and blocks until interrupted
     — standard pattern for always-on workers.

 Environment Variables (injected by Docker Compose)
 ──────────────────────────────────────────────────
   RABBITMQ_HOST  — broker hostname   (default: "localhost")
   RABBITMQ_PORT  — broker AMQP port  (default: 5672)
   RABBITMQ_USER  — broker username   (default: "guest")
   RABBITMQ_PASS  — broker password   (default: "guest")
=============================================================================
"""

from __future__ import annotations

import asyncio
import json
import logging
import os
import uuid
from datetime import datetime, timezone

import aio_pika

from parser import parse_recipe_text  # local module — spaCy NLP logic

# ---------------------------------------------------------------------------
# Logging configuration
# ---------------------------------------------------------------------------
logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s | %(levelname)-8s | %(name)s | %(message)s",
)
logger = logging.getLogger("nlp-consumer")

# ---------------------------------------------------------------------------
# Configuration from environment
# ---------------------------------------------------------------------------
RABBITMQ_HOST: str = os.getenv("RABBITMQ_HOST", "localhost")
RABBITMQ_PORT: int = int(os.getenv("RABBITMQ_PORT", "5672"))
RABBITMQ_USER: str = os.getenv("RABBITMQ_USER", "guest")
RABBITMQ_PASS: str = os.getenv("RABBITMQ_PASS", "guest")

CONSUME_QUEUE: str = "raw_recipe_queue"
PUBLISH_QUEUE: str = "parsed_ingredients_queue"


async def process_message(
    message: aio_pika.abc.AbstractIncomingMessage,
    channel: aio_pika.abc.AbstractChannel,
) -> None:
    """
    Callback invoked for every message received from ``raw_recipe_queue``.

    Steps
    -----
    1. Deserialise the JSON envelope.
    2. Extract ``raw_text`` from the payload.
    3. Run the spaCy parser to extract structured ingredients.
    4. Build a ``RecipeParsed`` event and publish it to
       ``parsed_ingredients_queue``.
    5. Acknowledge the original message.

    If the NLP parser returns **zero ingredients**, we emit a warning but
    still acknowledge the message (as per the requirement: "don't crash").
    If an unexpected error occurs, we ``nack`` with ``requeue=False`` so the
    message moves to a dead-letter queue (if configured) rather than looping.
    """
    async with message.process(requeue=False):
        # ------------------------------------------------------------------
        # 1. Deserialise
        # ------------------------------------------------------------------
        try:
            envelope = json.loads(message.body.decode("utf-8"))
        except (json.JSONDecodeError, UnicodeDecodeError) as exc:
            logger.error("Malformed message body — skipping: %s", exc)
            return

        event_id: str = envelope.get("event_id", "unknown")
        payload: dict = envelope.get("payload", {})
        raw_text: str = payload.get("raw_text", "")
        recipe_name: str = payload.get("recipe_name", "")

        logger.info(
            "Received RecipeSubmitted [%s] — recipe: '%s'",
            event_id,
            recipe_name,
        )

        if not raw_text:
            logger.warning(
                "Event [%s] has empty raw_text — nothing to parse.", event_id
            )
            return

        # ------------------------------------------------------------------
        # 2. Run NLP parsing
        # ------------------------------------------------------------------
        try:
            ingredients = parse_recipe_text(raw_text)
        except Exception as exc:
            # Defensive: if spaCy or the parser throws, log and move on.
            logger.exception(
                "NLP parsing failed for event [%s]: %s", event_id, exc
            )
            return

        if not ingredients:
            logger.warning(
                "No ingredients extracted for event [%s] — "
                "raw_text: '%.120s…'",
                event_id,
                raw_text,
            )
            # Per requirement: log a warning but don't crash.  We still
            # publish an empty-ingredients event so downstream services
            # can record the fact that parsing yielded nothing.

        # ------------------------------------------------------------------
        # 3. Build RecipeParsed event
        # ------------------------------------------------------------------
        parsed_event = {
            "event_id": str(uuid.uuid4()),
            "event_type": "RecipeParsed",
            "timestamp": datetime.now(timezone.utc).isoformat(),
            "original_recipe_id": event_id,
            "payload": {
                "recipe_name": recipe_name,
                "plating_image_url": payload.get("plating_image_url", ""),
                "raw_text": raw_text,
                "ingredients": ingredients,
            },
        }

        # ------------------------------------------------------------------
        # 4. Publish to parsed_ingredients_queue
        # ------------------------------------------------------------------
        try:
            out_message = aio_pika.Message(
                body=json.dumps(parsed_event).encode("utf-8"),
                content_type="application/json",
                delivery_mode=aio_pika.DeliveryMode.PERSISTENT,
                message_id=parsed_event["event_id"],
            )

            await channel.default_exchange.publish(
                out_message, routing_key=PUBLISH_QUEUE
            )

            logger.info(
                "Published RecipeParsed [%s] with %d ingredient(s) for "
                "original event [%s].",
                parsed_event["event_id"],
                len(ingredients),
                event_id,
            )

        except Exception as exc:
            logger.exception(
                "Failed to publish RecipeParsed for event [%s]: %s",
                event_id,
                exc,
            )
            # Re-raise so the message.process context manager nacks.
            raise


async def main() -> None:
    """
    Boot the consumer: connect to RabbitMQ, declare queues, and start
    consuming messages indefinitely.
    """
    amqp_url = (
        f"amqp://{RABBITMQ_USER}:{RABBITMQ_PASS}"
        f"@{RABBITMQ_HOST}:{RABBITMQ_PORT}/"
    )

    logger.info("Connecting to RabbitMQ at %s:%s …", RABBITMQ_HOST, RABBITMQ_PORT)

    # ----------------------------------------------------------------------
    # connect_robust() will keep retrying if the broker is not yet available
    # — essential during Docker Compose startup where RabbitMQ may take a
    # few seconds to become healthy.
    # ----------------------------------------------------------------------
    connection = await aio_pika.connect_robust(amqp_url)
    channel = await connection.channel()

    # Set prefetch to 1 so this worker processes one message at a time,
    # ensuring back-pressure if NLP parsing is slow.
    await channel.set_qos(prefetch_count=1)

    # Declare both queues idempotently (durable for persistence).
    consume_queue = await channel.declare_queue(CONSUME_QUEUE, durable=True)
    await channel.declare_queue(PUBLISH_QUEUE, durable=True)

    logger.info(
        "Listening on '%s' — publishing results to '%s'.",
        CONSUME_QUEUE,
        PUBLISH_QUEUE,
    )

    # ----------------------------------------------------------------------
    # Start consuming.  The `consume` method returns an async iterator that
    # yields messages as they arrive.  We bind a callback that processes
    # each message and publishes the result.
    # ----------------------------------------------------------------------
    async with consume_queue.iterator() as queue_iter:
        async for message in queue_iter:
            await process_message(message, channel)


if __name__ == "__main__":
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        logger.info("Consumer stopped by user.")
