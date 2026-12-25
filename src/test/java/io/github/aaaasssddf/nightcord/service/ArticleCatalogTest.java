package io.github.aaaasssddf.nightcord.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class ArticleCatalogTest {
    @Autowired ArticleCatalog catalog;

    @Test
    void lookupValidatesKeysEvenWhenSiteDoesNotExist() {
        assertThatThrownBy(() -> catalog.findPageId("catalog", "  ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> catalog.findSiteId("x".repeat(101))).isInstanceOf(IllegalArgumentException.class);
        assertThat(catalog.findPageId("catalog", "/post/")).isEmpty();
        assertThat(catalog.findSiteId("catalog")).isEmpty();
    }

    @Test
    void creationRequiresTheCallersTransaction() {
        assertThatThrownBy(() -> catalog.ensureSiteId("catalog")).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> catalog.ensurePageId("unused", "/a/")).isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    @Transactional
    void reusesNormalizedKeysWithinOneSiteAndKeepsOtherPathsSeparate() {
        String siteId = catalog.ensureSiteId(" catalog ");
        assertThat(catalog.ensureSiteId("catalog")).isEqualTo(siteId);
        String pageId = catalog.ensurePageId(siteId, " /文章/ ");
        assertThat(catalog.ensurePageId(siteId, "/文章/")).isEqualTo(pageId);
        assertThat(catalog.findPageId(" catalog ", " /文章/ ")).contains(pageId);
        assertThat(catalog.findPageId("catalog", "/文章")).isEmpty();
        assertThat(catalog.ensurePageId(catalog.ensureSiteId("other"), "/文章/")).isNotEqualTo(pageId);
    }
}
