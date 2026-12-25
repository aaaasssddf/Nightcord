package io.github.aaaasssddf.nightcord.service;

/** 在只读定位的基础上，为发布和正式导入提供按需创建能力。 */
interface ArticleCatalog extends ArticleLookup {
    /** 仅在发布或正式导入的事务中按需建站。 */
    String ensureSiteId(String siteKey);

    /** 使用已定位的站点 ID，批量导入时无需逐篇查询站点。 */
    String ensurePageId(String siteId, String articleId);
}
