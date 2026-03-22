"""
=============================================================================
 NLP Parsing Service — Ingredient Parser (spaCy)
=============================================================================
 Core NLP logic for extracting structured ingredient data from raw recipe
 text.  Uses spaCy's named-entity recognition and dependency parsing to
 identify quantities, units, and ingredient names.

 Public API
 ──────────
   parse_recipe_text(raw_text: str) -> list[dict]
       Returns a list of ingredient dicts, each with:
         • name          – ingredient name  (e.g. "spinach")
         • amount        – numeric quantity (e.g. 200)
         • unit          – measurement unit (e.g. "g")
         • preparation   – cooking state    (e.g. "boiled") or "raw"

   detect_preparation(text: str) -> str
       Scans a sentence for cooking-state keywords and returns the first
       match, defaulting to "raw".
=============================================================================
"""

from __future__ import annotations

import logging
import re
from typing import Optional

import spacy

logger = logging.getLogger("nlp-parser")

# ---------------------------------------------------------------------------
# Load the spaCy model once at module import time.
# The small English model ("en_core_web_sm") provides tokenisation, POS
# tagging, dependency parsing, and basic NER — sufficient for ingredient
# extraction without the memory footprint of the larger models.
# ---------------------------------------------------------------------------
try:
    nlp = spacy.load("en_core_web_sm")
    logger.info("spaCy model 'en_core_web_sm' loaded successfully.")
except OSError:
    logger.error(
        "spaCy model 'en_core_web_sm' not found. "
        "Install it with: python -m spacy download en_core_web_sm"
    )
    raise


# ---------------------------------------------------------------------------
# Cooking-state / preparation keywords
# ---------------------------------------------------------------------------
# Ordered roughly by frequency in recipe text.  The helper function scans
# the text for the first match; order therefore acts as a priority.
PREPARATION_KEYWORDS: list[str] = [
    "boiled",
    "fried",
    "steamed",
    "baked",
    "grilled",
    "roasted",
    "sautéed",
    "sauteed",
    "blanched",
    "poached",
    "braised",
    "smoked",
    "dried",
    "raw",
    "fresh",
    "frozen",
    "chopped",
    "diced",
    "minced",
    "sliced",
    "grated",
    "crushed",
    "mashed",
    "melted",
    "toasted",
]

# ---------------------------------------------------------------------------
# Common measurement units (normalised to lowercase)
# ---------------------------------------------------------------------------
UNIT_ALIASES: dict[str, str] = {
    "g": "g",
    "grams": "g",
    "gram": "g",
    "kg": "kg",
    "kilograms": "kg",
    "kilogram": "kg",
    "ml": "ml",
    "milliliters": "ml",
    "millilitres": "ml",
    "l": "l",
    "liters": "l",
    "litres": "l",
    "liter": "l",
    "litre": "l",
    "oz": "oz",
    "ounce": "oz",
    "ounces": "oz",
    "lb": "lb",
    "lbs": "lb",
    "pound": "lb",
    "pounds": "lb",
    "cup": "cup",
    "cups": "cup",
    "tbsp": "tbsp",
    "tablespoon": "tbsp",
    "tablespoons": "tbsp",
    "tsp": "tsp",
    "teaspoon": "tsp",
    "teaspoons": "tsp",
    "pinch": "pinch",
    "clove": "clove",
    "cloves": "clove",
    "piece": "piece",
    "pieces": "piece",
    "slice": "slice",
    "slices": "slice",
    "large": "whole",
    "medium": "whole",
    "small": "whole",
    "whole": "whole",
}

# Regex: captures a leading number (int or decimal) optionally followed by a
# unit, then the remaining text as the ingredient name.
# Examples matched:
#   "200g spaghetti"          → (200, "g",    "spaghetti")
#   "2 large eggs"            → (2,   "large","eggs")
#   "1/2 cup olive oil"       → (0.5, "cup",  "olive oil")
#   "salt and pepper to taste" → no match (no leading number)
_INGREDIENT_PATTERN = re.compile(
    r"^\s*"
    r"(?P<amount>\d+(?:[./]\d+)?)"       # numeric amount (supports 1/2, 0.5)
    r"\s*"
    r"(?P<unit>[a-zA-Zé]+)?"             # optional unit token
    r"\s+"
    r"(?P<name>.+)"                      # rest = ingredient name
    r"$",
    re.IGNORECASE,
)


def detect_preparation(text: str) -> str:
    """
    Scan *text* for cooking-state keywords and return the first match.

    Parameters
    ----------
    text : str
        A single ingredient fragment or full sentence.

    Returns
    -------
    str
        The detected preparation style, or ``"raw"`` if none is found.
    """
    lowered = text.lower()
    for keyword in PREPARATION_KEYWORDS:
        if keyword in lowered:
            return keyword
    return "raw"


def _parse_fraction(value: str) -> Optional[float]:
    """Convert a string like '1/2' or '200' to a float, or None on failure."""
    try:
        if "/" in value:
            num, denom = value.split("/", 1)
            return float(num) / float(denom)
        return float(value)
    except (ValueError, ZeroDivisionError):
        return None


def _normalise_unit(token: str) -> str:
    """Map a raw unit token to its canonical form."""
    return UNIT_ALIASES.get(token.lower(), token.lower())


def parse_recipe_text(raw_text: str) -> list[dict]:
    """
    Extract structured ingredient records from unstructured recipe text.

    Strategy
    --------
    1. Split the text on commas and newlines to isolate individual ingredient
       fragments.
    2. For each fragment, attempt a regex match to pull out a numeric amount,
       an optional unit, and the ingredient name.
    3. Run spaCy NER on the fragment; if the regex missed the name but spaCy
       found a relevant entity, use that instead.
    4. Detect the preparation style for each fragment.
    5. Collect and return all successfully parsed ingredients.

    Parameters
    ----------
    raw_text : str
        The raw, unstructured recipe text.

    Returns
    -------
    list[dict]
        Each dict has keys: ``name``, ``amount``, ``unit``, ``preparation``.
        Returns an empty list if no ingredients could be extracted.
    """
    # Split on commas, newlines, and semicolons to handle varied formats.
    fragments = re.split(r"[,\n;]+", raw_text)
    ingredients: list[dict] = []

    for fragment in fragments:
        fragment = fragment.strip()
        if not fragment:
            continue

        # ----- Attempt regex-based extraction --------------------------------
        match = _INGREDIENT_PATTERN.match(fragment)

        if match:
            amount = _parse_fraction(match.group("amount"))
            raw_unit = match.group("unit") or ""
            name = match.group("name").strip()

            # If the "unit" token is actually part of the ingredient name
            # (e.g. "2 large eggs" → unit="large", name="eggs"), fold it
            # back into the name and set unit to "whole".
            unit = _normalise_unit(raw_unit) if raw_unit else "whole"

            # Clean trailing qualifiers like "to taste", "as needed"
            name = re.sub(
                r"\s+(to taste|as needed|for garnish|optional)$",
                "",
                name,
                flags=re.IGNORECASE,
            ).strip()

            if name:
                ingredients.append(
                    {
                        "name": name.lower(),
                        "amount": amount if amount is not None else 1.0,
                        "unit": unit,
                        "preparation": detect_preparation(fragment),
                    }
                )
                continue

        # ----- Fallback: spaCy NER extraction --------------------------------
        # If the regex didn't match (e.g. "salt and pepper to taste"), use
        # spaCy to find any noun chunks that look like food items.
        doc = nlp(fragment)
        for chunk in doc.noun_chunks:
            # Skip very short or stop-word-only chunks
            chunk_text = chunk.text.strip()
            if len(chunk_text) < 2:
                continue
            ingredients.append(
                {
                    "name": chunk_text.lower(),
                    "amount": 1.0,
                    "unit": "whole",
                    "preparation": detect_preparation(fragment),
                }
            )

    return ingredients
