package com.engine.nutrition.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * JPA entity representing a submitted recipe and its aggregated nutritional
 * profile.
 * <p>
 * Mapped to the {@code recipe_profiles} table in PostgreSQL.  Has a
 * {@link OneToMany} relationship with {@link IngredientResult}: one recipe
 * profile contains many individual ingredient calculation results.
 * <p>
 * The {@code eventId} (UUID) is the correlation key across all three
 * microservices — it is set by the Ingestion Service and propagated through
 * RabbitMQ events.
 */
@Entity
@Table(name = "recipe_profiles")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RecipeProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Unique event correlation ID — set by the Ingestion Service.
     */
    @Column(name = "event_id", nullable = false, unique = true)
    private UUID eventId;

    @Column(name = "recipe_name", nullable = false, length = 256)
    private String recipeName;

    @Column(name = "image_url", columnDefinition = "TEXT")
    private String imageUrl;

    @Column(name = "raw_text", columnDefinition = "TEXT")
    private String rawText;

    // -----------------------------------------------------------------------
    // Aggregated nutritional totals (computed from individual ingredients)
    // -----------------------------------------------------------------------

    @Column(name = "total_calories", precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal totalCalories = BigDecimal.ZERO;

    @Column(name = "total_protein_g", precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal totalProteinG = BigDecimal.ZERO;

    @Column(name = "total_carbs_g", precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal totalCarbsG = BigDecimal.ZERO;

    @Column(name = "total_fat_g", precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal totalFatG = BigDecimal.ZERO;

    @Column(name = "total_fiber_g", precision = 10, scale = 2)
    @Builder.Default
    private BigDecimal totalFiberG = BigDecimal.ZERO;

    // -----------------------------------------------------------------------
    // One-to-Many: each parsed ingredient has its own calculation result
    // -----------------------------------------------------------------------

    @OneToMany(
            mappedBy = "recipeProfile",
            cascade = CascadeType.ALL,
            orphanRemoval = true,
            fetch = FetchType.LAZY
    )
    @Builder.Default
    private List<IngredientResult> ingredientResults = new ArrayList<>();

    @Column(name = "status", nullable = false, length = 32)
    @Builder.Default
    private String status = "pending";

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();

    // -----------------------------------------------------------------------
    // Helper method for bidirectional relationship management
    // -----------------------------------------------------------------------

    /**
     * Adds an {@link IngredientResult} and sets the back-reference.
     */
    public void addIngredientResult(IngredientResult result) {
        ingredientResults.add(result);
        result.setRecipeProfile(this);
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = Instant.now();
    }
}
