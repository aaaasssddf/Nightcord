package io.github.aaaasssddf.nightcord.dto;

import java.util.List;

public record CommentPage(List<CommentView> comments, long count, long rootsCount, boolean more) {
    public static final CommentPage EMPTY = new CommentPage(List.of(), 0, 0, false);
}
