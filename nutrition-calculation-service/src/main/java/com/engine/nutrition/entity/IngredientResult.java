package com.engine.nutrition.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

/**
 * JPA entity representing the nutritional calculation result for a single
 * parsed ingredient within a recipe.
 * <p>
 * Mapped to the {@code ingredient_results} table.  Each row is the child
 * side of a {@link ManyToOne} relationship with {@link RecipeProfile}.
 * <p>
 * The nutritional values stored here are <b>adjusted</b> — they reflect the
 * base per-100g values from the ingredient lookup table, scaled by the
 * ingredient's amount and modified by a preparation multiplier (e.g. boiling
 * reduces protein retention to ~90%).
 */
@Entity
@Table(name = "ingredient_results")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class IngredientResult {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Back-reference to the parent recipe profile.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recipe_profile_id", nullable = false)
    private RecipeProfile recipeProfile;

    // -----------------------------------------------------------------------
    // Parsed ingredient metadata (from the NLP Parsing Service)
    // -----------------------------------------------------------------------

    @Column(name = "ingredient_name", nullable = false, length = 256)
    private String ingredientName;

    @Column(name = "amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(name = "unit", nullable = false, length = 32)
    private String unit;

    @Column(name = "preparation", nullable = false, length = 64)
    @Builder.Default
    private String preparation = "raw";

    // -----------------------------------------------------------------------
    // Adjusted nutritional values (after preparation multiplier)
    // -----------------------------------------------------------------------

    @Column(name = "calories", precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal calories = BigDecimal.ZERO;

    @Column(name = "protein_g", precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal proteinG = BigDecimal.ZERO;

    @Column(name = "carbs_g", precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal carbsG = BigDecimal.ZERO;

    @Column(name = "fat_g", precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal fatG = BigDecimal.ZERO;

    @Column(name = "fiber_g", precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal fiberG = BigDecimal.ZERO;

    /**
     * The multiplier that was applied based on the preparation method.
     * Stored for auditability.
     */
    @Column(name = "preparation_multiplier", precision = 4, scale = 2)
    @Builder.Default
    private BigDecimal preparationMultiplier = BigDecimal.ONE;
}
