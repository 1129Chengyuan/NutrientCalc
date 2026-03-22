"""
=============================================================================
 API Gateway / Ingestion Service — FastAPI Application
=============================================================================
 Microservice 1 in the Distributed Culinary Parsing Engine.

 Responsibilities
 ────────────────
   1. Accept incoming recipe analysis requests via a REST endpoint.
   2. Validate the payload using Pydantic models.
   3. Publish a "RecipeSubmitted" event to RabbitMQ so downstream services
      (NLP Parsing Service, Nutrition Calculation Service) can process it
      asynchronously.

 Async RabbitMQ Strategy
 ───────────────────────
   We use **aio-pika**, an asyncio-native AMQP 0-9-1 client, so that the
   FastAPI event loop is never blocked by broker I/O.

   • On application **startup**, we open a single TCP connection to RabbitMQ
     and create a reusable channel + queue declaration.  This avoids the
     overhead of connecting on every request.
   • On application **shutdown**, we gracefully close the connection so that
     no messages are lost in flight.
   • Each incoming request serialises the validated payload to JSON, wraps
     it in an aio-pika Message, and publishes it to the "raw_recipe_queue"
     default exchange routing.

 Environment Variables (injected by Docker Compose)
 ──────────────────────────────────────────────────
   RABBITMQ_HOST  — broker hostname   (default: "localhost")
   RABBITMQ_PORT  — broker AMQP port  (default: 5672)
   RABBITMQ_USER  — broker username   (default: "guest")
   RABBITMQ_PASS  — broker password   (default: "guest")
=============================================================================
"""

from __future__ import annotations

import json
import logging
import os
import uuid
from contextlib import asynccontextmanager
from datetime import datetime, timezone
from typing import Optional

import aio_pika
from fastapi import FastAPI, HTTPException, status
from pydantic import BaseModel, Field, HttpUrl

# ---------------------------------------------------------------------------
# Logging configuration
# ---------------------------------------------------------------------------
logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s | %(levelname)-8s | %(name)s | %(message)s",
)
logger = logging.getLogger("ingestion-service")

# ---------------------------------------------------------------------------
# Configuration from environment
# ---------------------------------------------------------------------------
RABBITMQ_HOST: str = os.getenv("RABBITMQ_HOST", "localhost")
RABBITMQ_PORT: int = int(os.getenv("RABBITMQ_PORT", "5672"))
RABBITMQ_USER: str = os.getenv("RABBITMQ_USER", "guest")
RABBITMQ_PASS: str = os.getenv("RABBITMQ_PASS", "guest")

QUEUE_NAME: str = "raw_recipe_queue"

# ---------------------------------------------------------------------------
# Module-level references to the RabbitMQ connection artefacts.
# These are populated during the application lifespan and shared across
# all request handlers via module scope (safe because FastAPI runs in a
# single asyncio event loop).
# ---------------------------------------------------------------------------
_rmq_connection: Optional[aio_pika.abc.AbstractRobustConnection] = None
_rmq_channel: Optional[aio_pika.abc.AbstractChannel] = None


# ---------------------------------------------------------------------------
# Application lifespan — manages async RabbitMQ connection
# ---------------------------------------------------------------------------
@asynccontextmanager
async def lifespan(app: FastAPI):
    """
    FastAPI lifespan context manager.

    On **startup** we:
      1. Build an AMQP URL from environment variables.
      2. Open a *robust* connection (aio-pika will automatically reconnect
         if the broker restarts — critical for container orchestration).
      3. Create a channel and declare the target queue as *durable* so that
         messages survive broker restarts.

    On **shutdown** we:
      1. Close the channel, then the connection, releasing TCP resources.
    """
    global _rmq_connection, _rmq_channel  # noqa: PLW0603

    amqp_url = f"amqp://{RABBITMQ_USER}:{RABBITMQ_PASS}@{RABBITMQ_HOST}:{RABBITMQ_PORT}/"
    logger.info("Connecting to RabbitMQ at %s:%s …", RABBITMQ_HOST, RABBITMQ_PORT)

    try:
        # ------------------------------------------------------------------
        # aio_pika.connect_robust() returns a connection that will
        # transparently re-establish itself after transient network failures
        # or broker restarts, which is essential in a containerised setup
        # where services may start in an unpredictable order.
        # ------------------------------------------------------------------
        _rmq_connection = await aio_pika.connect_robust(amqp_url)
        _rmq_channel = await _rmq_connection.channel()

        # ------------------------------------------------------------------
        # Declare the queue idempotently.  Setting `durable=True` instructs
        # RabbitMQ to persist the queue definition (and messages published
        # with delivery_mode=PERSISTENT) to disk.
        # ------------------------------------------------------------------
        await _rmq_channel.declare_queue(QUEUE_NAME, durable=True)
        logger.info("RabbitMQ channel ready — queue '%s' declared.", QUEUE_NAME)

    except Exception as exc:
        logger.error("Failed to connect to RabbitMQ: %s", exc)
        raise RuntimeError(
            "Could not establish RabbitMQ connection. "
            "Ensure the broker is reachable and credentials are correct."
        ) from exc

    # --- hand control to the application ---
    yield

    # --- shutdown ---
    logger.info("Shutting down RabbitMQ connection …")
    if _rmq_channel and not _rmq_channel.is_closed:
        await _rmq_channel.close()
    if _rmq_connection and not _rmq_connection.is_closed:
        await _rmq_connection.close()
    logger.info("RabbitMQ connection closed.")


# ---------------------------------------------------------------------------
# FastAPI application instance
# ---------------------------------------------------------------------------
app = FastAPI(
    title="Distributed Culinary Parsing Engine — Ingestion Service",
    description=(
        "Accepts raw recipe text and food-photography metadata, then "
        "publishes a RecipeSubmitted event for downstream NLP processing."
    ),
    version="1.0.0",
    lifespan=lifespan,
)


# ---------------------------------------------------------------------------
# Pydantic request / response models
# ---------------------------------------------------------------------------
class RecipeRequest(BaseModel):
    """
    Inbound payload for a recipe analysis request.

    Attributes
    ----------
    recipe_name : str
        Human-readable name of the recipe (e.g. "Spaghetti Carbonara").
    plating_image_url : HttpUrl
        URL pointing to a food-photography image for metadata extraction.
    raw_text : str
        Unstructured recipe text containing ingredients and instructions.
    """

    recipe_name: str = Field(
        ...,
        min_length=1,
        max_length=256,
        examples=["Classic Spaghetti Carbonara"],
    )
    plating_image_url: HttpUrl = Field(
        ...,
        examples=["https://images.example.com/carbonara.jpg"],
    )
    raw_text: str = Field(
        ...,
        min_length=10,
        max_length=10_000,
        examples=[
            "200g spaghetti, 100g guanciale, 2 large eggs, "
            "50g Pecorino Romano, salt and black pepper to taste."
        ],
    )


class RecipeResponse(BaseModel):
    """
    Confirmation returned to the client after a successful submission.
    """

    event_id: str = Field(
        ..., description="Unique identifier for the published event."
    )
    status: str = Field(
        ..., description="Processing status (always 'submitted')."
    )
    message: str = Field(
        ..., description="Human-readable confirmation message."
    )


# ---------------------------------------------------------------------------
# API Endpoint
# ---------------------------------------------------------------------------
@app.post(
    "/api/v1/recipes/analyze",
    response_model=RecipeResponse,
    status_code=status.HTTP_202_ACCEPTED,
    summary="Submit a recipe for asynchronous nutritional analysis",
    tags=["recipes"],
)
async def analyze_recipe(payload: RecipeRequest) -> RecipeResponse:
    """
    **POST /api/v1/recipes/analyze**

    Accepts a recipe analysis request, validates it, and publishes a
    *RecipeSubmitted* event to the ``raw_recipe_queue`` on RabbitMQ.

    The response is returned immediately with HTTP 202 (Accepted) because
    the actual NLP parsing and nutritional calculation happen asynchronously
    in downstream services.

    Parameters
    ----------
    payload : RecipeRequest
        JSON body containing ``recipe_name``, ``plating_image_url``, and
        ``raw_text``.

    Returns
    -------
    RecipeResponse
        Confirmation with the unique ``event_id`` for traceability.

    Raises
    ------
    HTTPException (503)
        If the RabbitMQ channel is not available (e.g. broker is down).
    HTTPException (500)
        If an unexpected error occurs during message publishing.
    """

    # --- Guard: ensure the broker channel is available -----------------------
    if _rmq_channel is None or _rmq_channel.is_closed:
        logger.error("RabbitMQ channel is unavailable.")
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Message broker is currently unavailable. Please retry.",
        )

    # --- Build the event envelope --------------------------------------------
    event_id = str(uuid.uuid4())
    event = {
        "event_id": event_id,
        "event_type": "RecipeSubmitted",
        "timestamp": datetime.now(timezone.utc).isoformat(),
        "payload": {
            "recipe_name": payload.recipe_name,
            "plating_image_url": str(payload.plating_image_url),
            "raw_text": payload.raw_text,
        },
    }

    # --- Publish to RabbitMQ -------------------------------------------------
    try:
        message = aio_pika.Message(
            body=json.dumps(event).encode("utf-8"),
            content_type="application/json",
            # PERSISTENT delivery mode ensures the message is written to disk
            # so it survives broker restarts (requires a durable queue).
            delivery_mode=aio_pika.DeliveryMode.PERSISTENT,
            message_id=event_id,
        )

        # Publish to the default exchange with the queue name as routing key.
        # The default exchange routes messages to the queue whose name matches
        # the routing key — a simple but effective pattern for point-to-point
        # messaging.
        await _rmq_channel.default_exchange.publish(
            message,
            routing_key=QUEUE_NAME,
        )

        logger.info(
            "Published RecipeSubmitted event [%s] for recipe '%s'.",
            event_id,
            payload.recipe_name,
        )

    except Exception as exc:
        logger.exception("Failed to publish message to RabbitMQ.")
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail="Failed to enqueue recipe for processing.",
        ) from exc

    # --- Return confirmation to the client -----------------------------------
    return RecipeResponse(
        event_id=event_id,
        status="submitted",
        message=(
            f"Recipe '{payload.recipe_name}' has been accepted and is "
            f"queued for nutritional analysis."
        ),
    )


# ---------------------------------------------------------------------------
# Health-check endpoint (useful for container orchestration)
# ---------------------------------------------------------------------------
@app.get("/health", tags=["ops"], summary="Liveness probe")
async def health_check():
    """Return a simple health status for load-balancer / orchestrator probes."""
    return {"status": "healthy"}
