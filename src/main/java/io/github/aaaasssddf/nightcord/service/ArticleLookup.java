package io.github.aaaasssddf.nightcord.service;

import java.util.Optional;

/** 只读定位接口。查询端不能通过该接口创建站点或文章。 */
interface ArticleLookup {
    Optional<String> findSiteId(String siteKey);

    Optional<String> findPageId(String siteKey, String articleId);
}
