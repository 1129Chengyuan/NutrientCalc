# Distributed Culinary Parsing Engine

An event-driven microservices backend that ingests unstructured recipe text and food-photography metadata, uses NLP to extract discrete ingredients, and calculates aggregated nutritional profiles.

## Architecture

```
┌──────────────┐       ┌─────────────┐       ┌──────────────────────────┐
│   Client     │──────▶│  Ingestion   │──────▶│       RabbitMQ           │
│  (REST API)  │ POST  │  Service     │ pub   │  raw_recipe_queue        │
└──────────────┘       │  (FastAPI)   │       └──────┬───────────────────┘
                       └──────────────┘              │  RecipeSubmitted
                                                     ▼
                                              ┌──────────────┐
                                              │  NLP Parsing  │
                                              │  Service      │
                                              │  (spaCy)      │
                                              └──────┬───────┘
                                                     │  RecipeParsed
                                                     ▼
                                              ┌──────────────────────────┐
                                              │  Nutrition Calculation   │
                                              │  Service (Spring Boot)   │
                                              │         ▼                │
                                              │    PostgreSQL            │
                                              └──────────────────────────┘
```

## Quick Start

```bash
# Clone and navigate into the project
cd nutritional-parsing-engine

# Start all infrastructure (RabbitMQ, PostgreSQL) and the Ingestion Service
docker compose up -d --build

# Verify everything is running
docker compose ps

# Submit a test recipe
curl -s -X POST http://localhost:8000/api/v1/recipes/analyze \
  -H "Content-Type: application/json" \
  -d '{
    "recipe_name": "Classic Spaghetti Carbonara",
    "plating_image_url": "https://images.example.com/carbonara.jpg",
    "raw_text": "200g spaghetti, 100g guanciale, 2 large eggs, 50g Pecorino Romano, salt and black pepper to taste."
  }'
```

## Services

| Service | Tech Stack | Port | Description |
|---------|-----------|------|-------------|
| Ingestion Service | Python / FastAPI | 8000 | REST API gateway; validates & publishes events |
| NLP Parsing Service | Python / spaCy | — | Consumes events; extracts ingredients via NLP |
| Nutrition Calculation | Java / Spring Boot | — | Queries PostgreSQL; computes nutritional profiles |
| RabbitMQ | AMQP 0-9-1 | 5672 / 15672 | Message broker (management UI at `:15672`) |
| PostgreSQL | SQL | 5432 | Relational store for nutritional data |

## Project Structure

```
nutritional-parsing-engine/
├── docker-compose.yml
├── README.md
├── infrastructure/
│   └── init.sql
├── api-gateway-ingestion/
│   ├── Dockerfile
│   ├── requirements.txt
│   └── main.py
├── nlp-parsing-service/          # (future)
└── nutrition-calculation-service/ # (future)
```

## Environment Variables

The Ingestion Service reads the following variables (defaults shown):

| Variable | Default | Description |
|----------|---------|-------------|
| `RABBITMQ_HOST` | `localhost` | RabbitMQ hostname |
| `RABBITMQ_PORT` | `5672` | RabbitMQ AMQP port |
| `RABBITMQ_USER` | `guest` | RabbitMQ username |
| `RABBITMQ_PASS` | `guest` | RabbitMQ password |
