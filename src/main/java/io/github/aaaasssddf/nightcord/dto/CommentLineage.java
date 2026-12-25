package io.github.aaaasssddf.nightcord.dto;

public record CommentLineage(int depth, int hidden) {
    public static final int MAX_DEPTH = 1000;

    public boolean visible() {
        return depth > 0 && hidden == 0;
    }
}
