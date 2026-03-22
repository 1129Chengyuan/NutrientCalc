# =============================================================================
# NLP Parsing Service — Dockerfile
# =============================================================================
# Builds the spaCy-based consumer worker.
#
# Note: The en_core_web_sm model (~12 MB) is downloaded at build time so it
# is baked into the image.  This avoids a network call on every container
# start and keeps runtime behaviour deterministic.
# =============================================================================

FROM python:3.11-slim AS base

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

WORKDIR /app

# ---------------------------------------------------------------------------
# Install Python dependencies + spaCy model
# ---------------------------------------------------------------------------
COPY requirements.txt .
RUN pip install --no-cache-dir --upgrade pip \
    && pip install --no-cache-dir -r requirements.txt \
    && python -m spacy download en_core_web_sm

# ---------------------------------------------------------------------------
# Copy application source
# ---------------------------------------------------------------------------
COPY . .

# ---------------------------------------------------------------------------
# Run the consumer worker
# ---------------------------------------------------------------------------
# The consumer is a long-running process; no HTTP port is exposed.
CMD ["python", "consumer.py"]
