package io.github.aaaasssddf.nightcord.repository;

import io.github.aaaasssddf.nightcord.dto.AttachmentInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
@Sql(statements = {
        "INSERT INTO sites(id, site_key, name, created_at) VALUES ('s1','files','Files',1)",
        "INSERT INTO pages(id, site_id, external_id, created_at, updated_at) VALUES ('p1','s1','post',1,1)",
        """
        INSERT INTO comments(id, page_id, nickname, content, created_at, updated_at)
        VALUES ('c1','p1','Guest','A',1,1), ('c2','p1','Guest','B',1,1), ('c3','p1','Guest','C',1,1);
        """
})
class AttachmentRepositoryTest {
    @Autowired
    AttachmentRepository attachments;

    @Test
    void preservesMetadataAndDeletesOnlyOnce() {
        var item = new AttachmentInfo("a1", "c1", "照片.png", "image/png", 4_294_967_296L, 1_800_000_000_000L);
        attachments.insert(item);
        assertThat(attachments.find(item.id())).contains(item);
        assertThat(attachments.count("c1")).isOne();
        assertThat(attachments.count("c2")).isZero();

        assertThat(attachments.delete(item.id())).isTrue();
        assertThat(attachments.find(item.id())).isEmpty();
        assertThat(attachments.delete(item.id())).isFalse();
        assertThat(attachments.count("c1")).isZero();
    }

    @Test
    void limitsBatchToRequestedCommentsAndUsesStableOrdering() {
        var later = new AttachmentInfo("a1", "c1", "a.png", "image/png", 1, 20);
        var first = new AttachmentInfo("a2", "c1", "b.png", "image/png", 2, 10);
        var tied = new AttachmentInfo("a3", "c1", "c.png", "image/png", 3, 10);
        var next = new AttachmentInfo("a4", "c2", "d.png", "image/png", 4, 5);
        var other = new AttachmentInfo("a5", "c3", "e.png", "image/png", 5, 1);
        List.of(other, next, tied, later, first).forEach(attachments::insert);

        assertThat(attachments.forComments(List.of())).isEmpty();
        assertThat(attachments.forComments(List.of("missing"))).isEmpty();
        assertThat(attachments.forComments(List.of("c2", "c1", "c1"))).containsExactly(first, tied, later, next);
    }
}
