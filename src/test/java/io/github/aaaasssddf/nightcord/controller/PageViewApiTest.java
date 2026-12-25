package io.github.aaaasssddf.nightcord.controller;

import io.github.aaaasssddf.nightcord.service.PageViewService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class PageViewApiTest {
    @Autowired MockMvc mvc;
    @Autowired PageViewService views;
    @Autowired JdbcTemplate jdbc;

    private ResultActions send(String url, String json) throws Exception {
        return mvc.perform(post(url).contentType("application/json").content(json));
    }

    @Test
    void allThreeClientsShareViewsBeforeAnyCommentsExist() throws Exception {
        mvc.perform(get("/api/sites/Blog/views")).andExpect(status().isOk()).andExpect(jsonPath("$.pv").value(0));
        send("/waline/Blog/api/article?lang=zh-CN", """
                {"path":"/文章/","type":"time","action":"inc"}
                """).andExpect(status().isOk()).andExpect(content().json("""
                {"errno":0,"errmsg":"","data":[{"time":1}]}
                """));
        send("/api/v2/pages/pv", """
                {"site_name":"Blog","page_key":"/文章/","page_title":"标题"}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.pv").value(2));
        send("/api/twikoo/Blog", """
                {"event":"COUNTER_GET","url":"/文章/","href":"https://blog.example/文章/","title":"标题"}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.time").value(3));
        mvc.perform(get("/api/v2/comments").param("site_name", "Blog").param("page_key", "/文章/"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.count").value(0))
                .andExpect(jsonPath("$.page.pv").value(3));
        mvc.perform(get("/waline/Blog/api/article").param("path", "/文章/,/missing/,/文章/").param("type", "time"))
                .andExpect(status().isOk()).andExpect(content().json("""
                        {"errno":0,"errmsg":"","data":[{"time":3},{"time":0},{"time":3}]}
                        """, JsonCompareMode.STRICT));
        mvc.perform(get("/api/v2/stats/page_pv").param("site_name", "Blog").param("page_keys", "/missing/,/文章/"))
                .andExpect(status().isOk()).andExpect(content().json("""
                        {"data":{"/missing/":0,"/文章/":3}}
                        """));
        mvc.perform(get("/api/sites/Blog/views").param("articleId", "/文章/"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pv").value(3));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM page_views WHERE site_key = 'Blog'", Long.class))
                .isEqualTo(1);
    }

    @Test
    void nativeTotalsAreScopedToOneSiteAndPreserveDistinctPaths() throws Exception {
        send("/api/article", """
                {"type":"time","action":"inc","path":" /Post/ "}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.data[0].time").value(1));
        send("/api/v2/pages/pv", """
                {"page_key":"/Post/"}
                """).andExpect(jsonPath("$.pv").value(2));
        send("/api/twikoo", """
                {"event":"COUNTER_GET","url":"/Post/"}
                """).andExpect(jsonPath("$.time").value(3));
        mvc.perform(get("/api/article").param("path", "/Post/")).andExpect(jsonPath("$.data[0].time").value(3));
        for (String path : new String[]{"/post/", "/Post"}) {
            mvc.perform(post("/api/sites/Twilight/views").param("articleId", path))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.pv").value(1));
        }
        mvc.perform(post("/api/sites/Other/views").param("articleId", "/Post/")).andExpect(jsonPath("$.pv").value(1));
        mvc.perform(get("/api/sites/Twilight/views")).andExpect(jsonPath("$.pv").value(5));
        mvc.perform(get("/api/sites/Other/views")).andExpect(jsonPath("$.pv").value(1));
    }

    @Test
    void invalidWritesAndExcessiveBatchesCannotChangeCounts() throws Exception {
        send("/api/article", """
                {"type":"time","action":"dec","path":"/a"}
                """).andExpect(status().isBadRequest());
        send("/api/article", """
                {"type":"reaction","action":"inc","path":"/a"}
                """).andExpect(status().isBadRequest());
        send("/api/v2/pages/pv", "{}").andExpect(status().isBadRequest());
        send("/api/twikoo", """
                {"event":"COUNTER_GET","url":"  "}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(post("/api/sites/Twilight/views")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/sites/Twilight/views").param("articleId", "x".repeat(201)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/article").param("path", String.join(",", Collections.nCopies(101, "/a"))))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/sites/Twilight/views")).andExpect(jsonPath("$.pv").value(0));
    }

    @Test
    void onlyAllowedOriginsCanReportFromTheBrowser() throws Exception {
        mvc.perform(options("/waline/Blog/api/article").header("Origin", "https://blog.example")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "https://blog.example"));
        mvc.perform(post("/api/sites/Blog/views").param("articleId", "/a").header("Origin", "https://other.example"))
                .andExpect(status().isForbidden());
        assertThat(views.siteTotal("Blog")).isZero();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void eachConcurrentVisitReturnsItsOwnIncrement() throws Exception {
        String site = UUID.randomUUID().toString();
        try (var executor = Executors.newFixedThreadPool(6)) {
            var tasks = executor.invokeAll(Collections.<Callable<Long>>nCopies(24,
                    () -> views.increment(site, "/parallel/")));
            var counts = new ArrayList<Long>();
            for (var task : tasks) counts.add(task.get());
            assertThat(counts).containsExactlyInAnyOrderElementsOf(LongStream.rangeClosed(1, 24).boxed().toList());
            assertThat(views.siteTotal(site)).isEqualTo(24);
        } finally {
            jdbc.update("DELETE FROM page_views WHERE site_key = ?", site);
        }
    }
}
