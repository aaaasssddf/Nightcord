package io.github.aaaasssddf.nightcord.repository;

import io.github.aaaasssddf.nightcord.entity.PageEntity;

import java.util.Optional;

public interface PageRepository {
    Optional<PageEntity> findBySiteIdAndExternalId(String siteId, String externalId);

    PageEntity save(PageEntity page);
}
