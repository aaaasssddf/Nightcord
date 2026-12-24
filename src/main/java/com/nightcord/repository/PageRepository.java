package com.nightcord.repository;

import com.nightcord.entity.PageEntity;

import java.util.Optional;

public interface PageRepository {
    Optional<PageEntity> findBySiteIdAndExternalId(String siteId, String externalId);

    PageEntity save(PageEntity page);
}
