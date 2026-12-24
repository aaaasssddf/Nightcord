package com.nightcord.repository.sql;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.nightcord.entity.SiteEntity;
import com.nightcord.mapper.SiteMapper;
import com.nightcord.repository.SiteRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public class SqlSiteRepository implements SiteRepository {
    private final SiteMapper mapper;

    public SqlSiteRepository(SiteMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<SiteEntity> findBySiteKey(String siteKey) {
        return Optional.ofNullable(mapper.selectOne(
                Wrappers.lambdaQuery(SiteEntity.class).eq(SiteEntity::getSiteKey, siteKey)
        ));
    }

    @Override
    public SiteEntity save(SiteEntity site) {
        mapper.insert(site);
        return site;
    }
}
