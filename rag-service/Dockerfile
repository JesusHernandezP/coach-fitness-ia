# syntax=docker/dockerfile:1.7
FROM ghcr.io/astral-sh/uv:0.11.28 AS uv

FROM python:3.11-slim-bookworm AS base
ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    UV_PROJECT_ENVIRONMENT=/opt/venv \
    HF_HOME=/opt/huggingface \
    PATH=/opt/venv/bin:$PATH
COPY --from=uv /uv /uvx /bin/
RUN apt-get update && apt-get install -y --no-install-recommends \
    tesseract-ocr \
    tesseract-ocr-eng \
    tesseract-ocr-spa \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY pyproject.toml uv.lock ./
RUN uv sync --frozen --no-dev
COPY scripts/preload_model.py scripts/preload_model.py
RUN uv run --no-sync python scripts/preload_model.py
COPY scripts scripts
COPY app app
COPY evals evals
COPY alembic.ini ./
COPY migrations migrations

FROM base AS test
RUN uv sync --frozen --group dev
COPY tests tests
CMD ["uv", "run", "--no-sync", "pytest", "-q"]

FROM base AS runtime
RUN useradd --create-home --uid 10001 appuser \
    && chown -R appuser:appuser /app /opt/huggingface
USER appuser
EXPOSE 8000
CMD ["uv", "run", "--no-sync", "uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000", "--workers", "1"]
