package io.github.aaaasssddf.nightcord.dto;

public record CommentWindow(long offset, int limit, boolean flat, boolean ascending, Long before, boolean cursor) {
    public CommentWindow(long offset, int limit, boolean flat, boolean ascending, Long before) {
        this(offset, limit, flat, ascending, before, before != null);
    }

    public static CommentWindow cursor(int limit, Long before) {
        return new CommentWindow(0, limit, false, false, before, true);
    }

    public CommentWindow {
        if (offset < 0 || offset > Integer.MAX_VALUE || limit < 1 || limit > 100 || (before != null && before < 0)) {
            throw new IllegalArgumentException("Invalid pagination");
        }
    }
}
