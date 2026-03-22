-- =============================================================================
-- Distributed Culinary Parsing Engine — PostgreSQL Schema Initialisation
-- =============================================================================
-- This script runs automatically on the FIRST launch of the PostgreSQL
-- container (via the docker-entrypoint-initdb.d mechanism).
--
-- It creates the foundational tables required by the Nutrition Calculation
-- Service (Microservice 3).
-- =============================================================================

-- ---------------------------------------------------------------------------
-- Nutritional reference data — one row per known ingredient
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ingredients (
    id              SERIAL PRIMARY KEY,
    name            VARCHAR(256) NOT NULL UNIQUE,
    calories        NUMERIC(8, 2) NOT NULL DEFAULT 0,   -- per 100 g
    protein_g       NUMERIC(8, 2) NOT NULL DEFAULT 0,
    carbs_g         NUMERIC(8, 2) NOT NULL DEFAULT 0,
    fat_g           NUMERIC(8, 2) NOT NULL DEFAULT 0,
    fiber_g         NUMERIC(8, 2) NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT NOW()
);

-- ---------------------------------------------------------------------------
-- Submitted recipes and their final nutritional profiles
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS recipe_profiles (
    id              SERIAL PRIMARY KEY,
    event_id        UUID          NOT NULL UNIQUE,
    recipe_name     VARCHAR(256)  NOT NULL,
    image_url       TEXT,
    total_calories  NUMERIC(10, 2),
    total_protein_g NUMERIC(10, 2),
    total_carbs_g   NUMERIC(10, 2),
    total_fat_g     NUMERIC(10, 2),
    total_fiber_g   NUMERIC(10, 2),
    raw_text        TEXT,
    parsed_ingredients JSONB,     -- stores the NLP-extracted ingredient list
    status          VARCHAR(32)   NOT NULL DEFAULT 'pending',
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT NOW()
);

-- Index for quick look-ups by event_id (the correlation key across services)
CREATE INDEX IF NOT EXISTS idx_recipe_profiles_event_id ON recipe_profiles (event_id);
