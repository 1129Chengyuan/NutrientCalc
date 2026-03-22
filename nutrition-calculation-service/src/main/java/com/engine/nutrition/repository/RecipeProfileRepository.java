package com.engine.nutrition.repository;

import com.engine.nutrition.entity.RecipeProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data JPA repository for {@link RecipeProfile} entities.
 * <p>
 * Spring auto-generates the implementation at runtime — no boilerplate
 * CRUD code required.
 */
@Repository
public interface RecipeProfileRepository extends JpaRepository<RecipeProfile, Long> {

    /**
     * Look up a recipe profile by its cross-service correlation ID.
     *
     * @param eventId the UUID assigned by the Ingestion Service
     * @return the matching profile, if it exists
     */
    Optional<RecipeProfile> findByEventId(UUID eventId);
}
