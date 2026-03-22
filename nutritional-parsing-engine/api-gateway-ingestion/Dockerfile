# =============================================================================
# API Gateway / Ingestion Service — Dockerfile
# =============================================================================
# Build a lightweight production image for the FastAPI ingestion service.
#
# Strategy:
#   1. Start from the official Python 3.11 slim image to keep the image small.
#   2. Install OS-level dependencies required by some Python packages.
#   3. Copy and install Python requirements first (layer caching optimisation).
#   4. Copy application source code.
#   5. Run uvicorn with a production-friendly configuration.
# =============================================================================

FROM python:3.11-slim AS base

# Prevent Python from writing .pyc files and enable unbuffered stdout/stderr
# so that log lines appear immediately in `docker compose logs`.
ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

WORKDIR /app

# ---------------------------------------------------------------------------
# Install Python dependencies
# ---------------------------------------------------------------------------
# Copying requirements.txt first leverages Docker's build cache: if the file
# hasn't changed, Docker reuses the cached layer and skips `pip install`.
COPY requirements.txt .
RUN pip install --no-cache-dir --upgrade pip \
    && pip install --no-cache-dir -r requirements.txt

# ---------------------------------------------------------------------------
# Copy application source
# ---------------------------------------------------------------------------
COPY . .

# ---------------------------------------------------------------------------
# Expose the default uvicorn port
# ---------------------------------------------------------------------------
EXPOSE 8000

# ---------------------------------------------------------------------------
# Run the ASGI server
# ---------------------------------------------------------------------------
# --host 0.0.0.0  → listen on all interfaces (required inside a container)
# --port 8000     → standard HTTP port for this service
# --workers 1     → single worker is appropriate for async I/O workloads;
#                    scale horizontally via container replicas instead.
# --log-level info → production-grade log verbosity
CMD ["uvicorn", "main:app", "--host", "0.0.0.0", "--port", "8000", "--workers", "1", "--log-level", "info"]
