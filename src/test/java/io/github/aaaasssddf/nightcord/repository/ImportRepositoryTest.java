package io.github.aaaasssddf.nightcord.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
class ImportRepositoryTest {
    @Test
    @Sql(statements = {
            "INSERT INTO sites(id, site_key, name, created_at) VALUES ('s', 'blog', 'Site', 1)",
            "INSERT INTO pages(id, site_id, external_id, created_at, updated_at) VALUES ('p','s','post',1,1)",
            """
            INSERT INTO comments(id, page_id, nickname, content, created_at, updated_at)
            VALUES ('root','p','A','First',1,1);
            """,
            """
            INSERT INTO comments(id, page_id, parent_id, root_id, nickname, content, created_at, updated_at)
            VALUES ('child','p','root','root','B','Reply',2,2);
            """
    })
    void resolvesRootsAndFingerprintsAcrossBatches(@Autowired ImportRepository imports) {
        imports.save("s", "legacy", "old-root", "root", "first");
        imports.save("s", "legacy", "old-child", "child", "second");

        // 主评论和回复位于两个查询分段中，回复仍应关联到同一个主评论。
        var keys = new ArrayList<String>();
        keys.add("old-root");
        for (int i = 1; i < 400; i++) keys.add("missing-" + i);
        keys.add("old-child");

        assertThat(imports.lookup("s", "legacy", keys)).containsExactlyInAnyOrderEntriesOf(Map.of(
                "old-root", new ImportRepository.Existing("root", "post", "root", "old-root", "first"),
                "old-child", new ImportRepository.Existing("child", "post", "root", "old-root", "second")));
        assertThat(imports.lookup("s", "legacy", List.of())).isEmpty();
        assertThat(imports.lookup("s", "other", List.of("old-root"))).isEmpty();
        assertThat(imports.lookup("other", "legacy", List.of("old-root"))).isEmpty();
    }
}
