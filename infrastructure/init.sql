-- =============================================================================
-- Distributed Culinary Parsing Engine — PostgreSQL Schema Initialisation
-- =============================================================================
-- This script runs automatically on the FIRST launch of the PostgreSQL
-- container (via the docker-entrypoint-initdb.d mechanism).
--
-- It creates:
--   1. The ingredients reference table (nutritional values per 100 g)
--   2. The recipe_profiles table (aggregated nutritional totals)
--   3. The ingredient_results table (per-ingredient calculations)
--   4. Seed data for common ingredients
-- =============================================================================

-- ---------------------------------------------------------------------------
-- Nutritional reference data — one row per known ingredient (per 100 g)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ingredients (
    id              SERIAL PRIMARY KEY,
    name            VARCHAR(256) NOT NULL UNIQUE,
    calories        NUMERIC(8, 2) NOT NULL DEFAULT 0,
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
    status          VARCHAR(32)   NOT NULL DEFAULT 'pending',
    created_at      TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ   NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_recipe_profiles_event_id
    ON recipe_profiles (event_id);

-- ---------------------------------------------------------------------------
-- Per-ingredient calculation results (child of recipe_profiles)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS ingredient_results (
    id                      SERIAL PRIMARY KEY,
    recipe_profile_id       INTEGER       NOT NULL REFERENCES recipe_profiles(id) ON DELETE CASCADE,
    ingredient_name         VARCHAR(256)  NOT NULL,
    amount                  NUMERIC(10, 2) NOT NULL DEFAULT 1,
    unit                    VARCHAR(32)   NOT NULL DEFAULT 'whole',
    preparation             VARCHAR(64)   NOT NULL DEFAULT 'raw',
    calories                NUMERIC(10, 2) DEFAULT 0,
    protein_g               NUMERIC(10, 2) DEFAULT 0,
    carbs_g                 NUMERIC(10, 2) DEFAULT 0,
    fat_g                   NUMERIC(10, 2) DEFAULT 0,
    fiber_g                 NUMERIC(10, 2) DEFAULT 0,
    preparation_multiplier  NUMERIC(4, 2)  DEFAULT 1.00
);

CREATE INDEX IF NOT EXISTS idx_ingredient_results_profile
    ON ingredient_results (recipe_profile_id);

-- ---------------------------------------------------------------------------
-- Seed data — common ingredients (values per 100 g)
-- ---------------------------------------------------------------------------
INSERT INTO ingredients (name, calories, protein_g, carbs_g, fat_g, fiber_g) VALUES
    ('spaghetti',       158,  5.8,  31.0,   0.9,  1.8),
    ('guanciale',       460, 12.0,   0.0,  45.0,  0.0),
    ('egg',             155, 13.0,   1.1,  11.0,  0.0),
    ('pecorino romano', 387, 32.0,   3.6,  27.0,  0.0),
    ('olive oil',       884,  0.0,   0.0, 100.0,  0.0),
    ('garlic',          149,  6.4,  33.1,   0.5,  2.1),
    ('onion',            40,  1.1,   9.3,   0.1,  1.7),
    ('tomato',           18,  0.9,   3.9,   0.2,  1.2),
    ('chicken breast',  165, 31.0,   0.0,   3.6,  0.0),
    ('salmon',          208, 20.0,   0.0,  13.0,  0.0),
    ('rice',            130,  2.7,  28.0,   0.3,  0.4),
    ('spinach',          23,  2.9,   3.6,   0.4,  2.2),
    ('broccoli',         35,  2.8,   7.2,   0.4,  2.6),
    ('potato',           77,  2.0,  17.5,   0.1,  2.2),
    ('salt',              0,  0.0,   0.0,   0.0,  0.0),
    ('pepper',           25,  1.0,   6.4,   0.3,  2.5),
    ('butter',          717,  0.9,   0.1,  81.0,  0.0),
    ('milk',             42,  3.4,   5.0,   1.0,  0.0),
    ('flour',           364, 10.3,  76.3,   1.0,  2.7),
    ('sugar',           387,  0.0,  99.8,   0.0,  0.0)
ON CONFLICT (name) DO NOTHING;
