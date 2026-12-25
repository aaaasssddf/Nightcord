package io.github.aaaasssddf.nightcord.repository.sql;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import io.github.aaaasssddf.nightcord.entity.SiteEntity;
import io.github.aaaasssddf.nightcord.mapper.SiteMapper;
import io.github.aaaasssddf.nightcord.repository.SiteRepository;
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
