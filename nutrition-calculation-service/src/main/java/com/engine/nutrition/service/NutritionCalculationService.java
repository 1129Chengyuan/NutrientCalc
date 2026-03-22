package com.engine.nutrition.service;

import com.engine.nutrition.entity.IngredientResult;
import com.engine.nutrition.entity.RecipeProfile;
import com.engine.nutrition.repository.RecipeProfileRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Core calculation engine for nutritional profiling.
 * <p>
 * Responsibilities:
 * <ol>
 *   <li>Look up base nutritional values per ingredient from an in-memory
 *       reference table (simulating a PostgreSQL lookup).</li>
 *   <li>Apply a <b>preparation multiplier</b> that models nutrient
 *       retention/loss during cooking (e.g. boiling reduces protein to ~90%
 *       of the raw value).</li>
 *   <li>Aggregate per-ingredient results into a total recipe profile.</li>
 *   <li>Persist the {@link RecipeProfile} and its child
 *       {@link IngredientResult} entities via JPA.</li>
 * </ol>
 *
 * <h3>Preparation Multipliers</h3>
 * <p>
 * Different cooking methods alter the bioavailability of nutrients.  The
 * multiplier is applied uniformly to calories, protein, carbs, fat, and
 * fibre for simplicity.  In a production system this would be a per-nutrient
 * matrix sourced from food-science databases (e.g. USDA retention factors).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class NutritionCalculationService {

    private final RecipeProfileRepository recipeProfileRepository;

    // -----------------------------------------------------------------------
    // Preparation → nutrient retention multiplier
    // -----------------------------------------------------------------------
    // Values model approximate % retention of nutrients relative to "raw".
    // Source inspiration: USDA Table of Nutrient Retention Factors.
    private static final Map<String, BigDecimal> PREPARATION_MULTIPLIERS = Map.ofEntries(
            Map.entry("raw",      new BigDecimal("1.00")),
            Map.entry("fresh",    new BigDecimal("1.00")),
            Map.entry("frozen",   new BigDecimal("0.95")),
            Map.entry("boiled",   new BigDecimal("0.90")),
            Map.entry("steamed",  new BigDecimal("0.93")),
            Map.entry("poached",  new BigDecimal("0.92")),
            Map.entry("blanched", new BigDecimal("0.88")),
            Map.entry("baked",    new BigDecimal("0.85")),
            Map.entry("roasted",  new BigDecimal("0.85")),
            Map.entry("grilled",  new BigDecimal("0.80")),
            Map.entry("fried",    new BigDecimal("0.75")),
            Map.entry("sautéed",  new BigDecimal("0.78")),
            Map.entry("sauteed",  new BigDecimal("0.78")),
            Map.entry("braised",  new BigDecimal("0.82")),
            Map.entry("smoked",   new BigDecimal("0.80")),
            Map.entry("dried",    new BigDecimal("0.70")),
            Map.entry("toasted",  new BigDecimal("0.85")),
            Map.entry("melted",   new BigDecimal("0.95")),
            Map.entry("chopped",  new BigDecimal("1.00")),
            Map.entry("diced",    new BigDecimal("1.00")),
            Map.entry("minced",   new BigDecimal("1.00")),
            Map.entry("sliced",   new BigDecimal("1.00")),
            Map.entry("grated",   new BigDecimal("1.00")),
            Map.entry("crushed",  new BigDecimal("1.00")),
            Map.entry("mashed",   new BigDecimal("0.95"))
    );

    // -----------------------------------------------------------------------
    // In-memory ingredient nutritional lookup (per 100 g)
    // -----------------------------------------------------------------------
    // In production, this would be a JPA query against the `ingredients`
    // table populated from USDA FoodData Central or a similar dataset.
    private static final Map<String, NutrientEntry> NUTRIENT_LOOKUP = Map.ofEntries(
            Map.entry("spaghetti",       new NutrientEntry(158, 5.8,  31.0,  0.9,  1.8)),
            Map.entry("pasta",           new NutrientEntry(158, 5.8,  31.0,  0.9,  1.8)),
            Map.entry("guanciale",       new NutrientEntry(460, 12.0,  0.0, 45.0,  0.0)),
            Map.entry("pancetta",        new NutrientEntry(460, 12.0,  0.0, 45.0,  0.0)),
            Map.entry("eggs",            new NutrientEntry(155, 13.0,  1.1, 11.0,  0.0)),
            Map.entry("egg",             new NutrientEntry(155, 13.0,  1.1, 11.0,  0.0)),
            Map.entry("pecorino romano", new NutrientEntry(387, 32.0,  3.6, 27.0,  0.0)),
            Map.entry("parmesan",        new NutrientEntry(431, 38.5,  4.1, 29.0,  0.0)),
            Map.entry("olive oil",       new NutrientEntry(884,  0.0,  0.0, 100.0, 0.0)),
            Map.entry("butter",          new NutrientEntry(717,  0.9,  0.1, 81.0,  0.0)),
            Map.entry("garlic",          new NutrientEntry(149,  6.4, 33.1,  0.5,  2.1)),
            Map.entry("onion",           new NutrientEntry( 40,  1.1,  9.3,  0.1,  1.7)),
            Map.entry("tomato",          new NutrientEntry( 18,  0.9,  3.9,  0.2,  1.2)),
            Map.entry("chicken breast",  new NutrientEntry(165, 31.0,  0.0,  3.6,  0.0)),
            Map.entry("chicken",         new NutrientEntry(239, 27.0,  0.0, 14.0,  0.0)),
            Map.entry("salmon",          new NutrientEntry(208, 20.0,  0.0, 13.0,  0.0)),
            Map.entry("rice",            new NutrientEntry(130,  2.7, 28.0,  0.3,  0.4)),
            Map.entry("spinach",         new NutrientEntry( 23,  2.9,  3.6,  0.4,  2.2)),
            Map.entry("broccoli",        new NutrientEntry( 35,  2.8,  7.2,  0.4,  2.6)),
            Map.entry("potato",          new NutrientEntry( 77,  2.0, 17.5,  0.1,  2.2)),
            Map.entry("carrot",          new NutrientEntry( 41,  0.9,  9.6,  0.2,  2.8)),
            Map.entry("salt",            new NutrientEntry(  0,  0.0,  0.0,  0.0,  0.0)),
            Map.entry("pepper",          new NutrientEntry( 25,  1.0,  6.4,  0.3,  2.5)),
            Map.entry("black pepper",    new NutrientEntry( 25,  1.0,  6.4,  0.3,  2.5)),
            Map.entry("sugar",           new NutrientEntry(387,  0.0, 99.8,  0.0,  0.0)),
            Map.entry("flour",           new NutrientEntry(364, 10.3, 76.3,  1.0,  2.7)),
            Map.entry("milk",            new NutrientEntry( 42,  3.4,  5.0,  1.0,  0.0)),
            Map.entry("cream",           new NutrientEntry(340,  2.1,  2.8, 36.0,  0.0)),
            Map.entry("mushroom",        new NutrientEntry( 22,  3.1,  3.3,  0.3,  1.0)),
            Map.entry("mushrooms",       new NutrientEntry( 22,  3.1,  3.3,  0.3,  1.0)),
            Map.entry("basil",           new NutrientEntry( 23,  3.2,  2.7,  0.6,  1.6)),
            Map.entry("oregano",         new NutrientEntry(265,  9.0, 69.0,  4.3, 42.5)),
            Map.entry("lemon",           new NutrientEntry( 29,  1.1,  9.3,  0.3,  2.8)),
            Map.entry("shrimp",          new NutrientEntry( 99, 24.0,  0.2,  0.3,  0.0)),
            Map.entry("beef",            new NutrientEntry(250, 26.0,  0.0, 15.0,  0.0)),
            Map.entry("pork",            new NutrientEntry(242, 27.0,  0.0, 14.0,  0.0)),
            Map.entry("tofu",            new NutrientEntry( 76,  8.0,  1.9,  4.8,  0.3)),
            Map.entry("avocado",         new NutrientEntry(160,  2.0,  8.5, 14.7,  6.7)),
            Map.entry("cheese",          new NutrientEntry(402, 25.0,  1.3, 33.0,  0.0))
    );

    /**
     * Default nutritional values used when an ingredient is not found in the
     * lookup table.  Prevents NPEs and allows the pipeline to continue.
     */
    private static final NutrientEntry DEFAULT_NUTRIENTS =
            new NutrientEntry(50, 2.0, 10.0, 1.0, 1.0);

    // -----------------------------------------------------------------------
    // Public API
    // -----------------------------------------------------------------------

    /**
     * Calculate and persist the full nutritional profile for a parsed recipe.
     *
     * @param originalRecipeId the UUID correlation key from the ingestion event
     * @param recipeName       human-readable recipe name
     * @param imageUrl         plating image URL (may be null)
     * @param rawText          original unstructured recipe text
     * @param ingredients      list of parsed ingredient maps from the NLP service
     *                         (each with keys: name, amount, unit, preparation)
     * @return the persisted {@link RecipeProfile}
     */
    @Transactional
    public RecipeProfile calculateAndPersist(
            String originalRecipeId,
            String recipeName,
            String imageUrl,
            String rawText,
            List<Map<String, Object>> ingredients
    ) {
        log.info("Calculating nutritional profile for recipe '{}' [{}]",
                recipeName, originalRecipeId);

        // --- Create the parent entity --------------------------------------
        RecipeProfile profile = RecipeProfile.builder()
                .eventId(UUID.fromString(originalRecipeId))
                .recipeName(recipeName)
                .imageUrl(imageUrl)
                .rawText(rawText)
                .status("processing")
                .build();

        // --- Accumulators for totals ---------------------------------------
        BigDecimal totalCalories = BigDecimal.ZERO;
        BigDecimal totalProtein  = BigDecimal.ZERO;
        BigDecimal totalCarbs    = BigDecimal.ZERO;
        BigDecimal totalFat      = BigDecimal.ZERO;
        BigDecimal totalFiber    = BigDecimal.ZERO;

        for (Map<String, Object> ing : ingredients) {
            String name        = ((String) ing.getOrDefault("name", "unknown")).toLowerCase().trim();
            double amount      = toDouble(ing.getOrDefault("amount", 1.0));
            String unit        = (String) ing.getOrDefault("unit", "whole");
            String preparation = (String) ing.getOrDefault("preparation", "raw");

            // 1. Look up base nutrients (per 100 g)
            NutrientEntry base = NUTRIENT_LOOKUP.getOrDefault(name, DEFAULT_NUTRIENTS);

            // 2. Resolve the preparation multiplier
            BigDecimal multiplier = PREPARATION_MULTIPLIERS
                    .getOrDefault(preparation.toLowerCase(), BigDecimal.ONE);

            // 3. Scale by amount.
            //    The NLP parser normalises amounts to grams where possible.
            //    For "whole" units we assume ~100 g per unit as a rough
            //    approximation (production would use a weight-per-piece table).
            BigDecimal scaleFactor = computeScaleFactor(amount, unit);

            // 4. Calculate adjusted values:
            //        adjusted = base_per_100g × scaleFactor × multiplier
            BigDecimal cal = base.calories().multiply(scaleFactor).multiply(multiplier);
            BigDecimal pro = base.proteinG().multiply(scaleFactor).multiply(multiplier);
            BigDecimal car = base.carbsG().multiply(scaleFactor).multiply(multiplier);
            BigDecimal fat = base.fatG().multiply(scaleFactor).multiply(multiplier);
            BigDecimal fib = base.fiberG().multiply(scaleFactor).multiply(multiplier);

            // 5. Build child entity
            IngredientResult result = IngredientResult.builder()
                    .ingredientName(name)
                    .amount(BigDecimal.valueOf(amount))
                    .unit(unit)
                    .preparation(preparation)
                    .calories(cal.setScale(2, RoundingMode.HALF_UP))
                    .proteinG(pro.setScale(2, RoundingMode.HALF_UP))
                    .carbsG(car.setScale(2, RoundingMode.HALF_UP))
                    .fatG(fat.setScale(2, RoundingMode.HALF_UP))
                    .fiberG(fib.setScale(2, RoundingMode.HALF_UP))
                    .preparationMultiplier(multiplier)
                    .build();

            profile.addIngredientResult(result);

            // 6. Accumulate totals
            totalCalories = totalCalories.add(cal);
            totalProtein  = totalProtein.add(pro);
            totalCarbs    = totalCarbs.add(car);
            totalFat      = totalFat.add(fat);
            totalFiber    = totalFiber.add(fib);

            log.debug("  {} ({}): cal={}, pro={}, carbs={}, fat={}, fiber={} [×{}]",
                    name, preparation,
                    cal.setScale(1, RoundingMode.HALF_UP),
                    pro.setScale(1, RoundingMode.HALF_UP),
                    car.setScale(1, RoundingMode.HALF_UP),
                    fat.setScale(1, RoundingMode.HALF_UP),
                    fib.setScale(1, RoundingMode.HALF_UP),
                    multiplier);
        }

        // --- Set totals and persist ----------------------------------------
        profile.setTotalCalories(totalCalories.setScale(2, RoundingMode.HALF_UP));
        profile.setTotalProteinG(totalProtein.setScale(2, RoundingMode.HALF_UP));
        profile.setTotalCarbsG(totalCarbs.setScale(2, RoundingMode.HALF_UP));
        profile.setTotalFatG(totalFat.setScale(2, RoundingMode.HALF_UP));
        profile.setTotalFiberG(totalFiber.setScale(2, RoundingMode.HALF_UP));
        profile.setStatus("completed");

        RecipeProfile saved = recipeProfileRepository.save(profile);

        log.info("Nutritional profile saved for '{}' [{}] — " +
                        "cal={}, pro={}, carbs={}, fat={}, fiber={}",
                recipeName, originalRecipeId,
                saved.getTotalCalories(),
                saved.getTotalProteinG(),
                saved.getTotalCarbsG(),
                saved.getTotalFatG(),
                saved.getTotalFiberG());

        return saved;
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    /**
     * Compute a scale factor relative to the base "per 100 g" values.
     * <ul>
     *   <li>{@code g}: amount / 100</li>
     *   <li>{@code kg}: amount × 10</li>
     *   <li>{@code ml / l}: treated like g / kg (rough density ≈ 1)</li>
     *   <li>{@code whole}: 1 unit ≈ 100 g</li>
     *   <li>other: default to amount / 100</li>
     * </ul>
     */
    private BigDecimal computeScaleFactor(double amount, String unit) {
        return switch (unit.toLowerCase()) {
            case "g"     -> BigDecimal.valueOf(amount).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
            case "kg"    -> BigDecimal.valueOf(amount).multiply(BigDecimal.TEN);
            case "ml"    -> BigDecimal.valueOf(amount).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
            case "l"     -> BigDecimal.valueOf(amount).multiply(BigDecimal.TEN);
            case "oz"    -> BigDecimal.valueOf(amount * 28.35).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
            case "lb"    -> BigDecimal.valueOf(amount * 453.6).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
            case "cup"   -> BigDecimal.valueOf(amount * 240).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
            case "tbsp"  -> BigDecimal.valueOf(amount * 15).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
            case "tsp"   -> BigDecimal.valueOf(amount * 5).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
            case "whole"  -> BigDecimal.valueOf(amount);  // 1 unit ≈ 100 g
            case "pinch" -> BigDecimal.valueOf(0.01);     // negligible
            default      -> BigDecimal.valueOf(amount).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
        };
    }

    /**
     * Safely coerce a value (possibly Integer or Double from JSON) to double.
     */
    private double toDouble(Object value) {
        if (value instanceof Number num) {
            return num.doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 1.0;
        }
    }

    // -----------------------------------------------------------------------
    // Nutrient entry record (per 100 g)
    // -----------------------------------------------------------------------

    /**
     * Immutable record holding base nutritional values per 100 g.
     */
    private record NutrientEntry(
            BigDecimal calories,
            BigDecimal proteinG,
            BigDecimal carbsG,
            BigDecimal fatG,
            BigDecimal fiberG
    ) {
        NutrientEntry(double cal, double pro, double carbs, double fat, double fiber) {
            this(
                    BigDecimal.valueOf(cal),
                    BigDecimal.valueOf(pro),
                    BigDecimal.valueOf(carbs),
                    BigDecimal.valueOf(fat),
                    BigDecimal.valueOf(fiber)
            );
        }
    }
}
