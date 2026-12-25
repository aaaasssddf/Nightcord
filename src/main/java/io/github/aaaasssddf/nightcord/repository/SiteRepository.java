package io.github.aaaasssddf.nightcord.repository;

import io.github.aaaasssddf.nightcord.entity.SiteEntity;

import java.util.Optional;

public interface SiteRepository {
    Optional<SiteEntity> findBySiteKey(String siteKey);

    SiteEntity save(SiteEntity site);
}
