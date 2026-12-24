package com.nightcord.repository;

import com.nightcord.entity.SiteEntity;

import java.util.Optional;

public interface SiteRepository {
    Optional<SiteEntity> findBySiteKey(String siteKey);

    SiteEntity save(SiteEntity site);
}
