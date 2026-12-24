package com.nightcord.repository.sql;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.nightcord.entity.PageEntity;
import com.nightcord.mapper.PageMapper;
import com.nightcord.repository.PageRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public class SqlPageRepository implements PageRepository {
    private final PageMapper mapper;

    public SqlPageRepository(PageMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<PageEntity> findBySiteIdAndExternalId(String siteId, String externalId) {
        return Optional.ofNullable(mapper.selectOne(
                Wrappers.lambdaQuery(PageEntity.class)
                        .eq(PageEntity::getSiteId, siteId)
                        .eq(PageEntity::getExternalId, externalId)
        ));
    }

    @Override
    public PageEntity save(PageEntity page) {
        mapper.insert(page);
        return page;
    }
}
