package app.cotejo.core;

import app.cotejo.vfs.VFile;
import java.util.List;

/** A pair of files or folders in a folder comparison. */
public final class FolderNode {
    public enum Status {
        PENDING, SAME, SIMILAR, DIFF, LEFT_NEWER, RIGHT_NEWER, LEFT, RIGHT, ERROR;
        public boolean different() { return this != SAME && this != SIMILAR && this != PENDING; }
    }

    public final FolderNode parent;
    public final String name;
    public volatile VFile left, right;
    /** Listing roots when an archive is shown as a folder; otherwise the files themselves. */
    public volatile VFile leftDir, rightDir;
    public final boolean dir;
    public volatile List<FolderNode> children = List.of();
    public volatile Status status = Status.PENDING;
    public volatile String error;
    /** Files were compared by content, not only by size and date. */
    public volatile boolean contentChecked;
    public boolean ignored, expanded;

    public FolderNode(FolderNode parent, String name, VFile left, VFile right, boolean dir) {
        this.parent = parent;
        this.name = name;
        this.left = leftDir = left;
        this.right = rightDir = right;
        this.dir = dir;
    }

    public VFile side(boolean l) { return l ? left : right; }
    public VFile dirSide(boolean l) { return l ? leftDir : rightDir; }

    /** True when a folder of the tree is really an archive file. */
    public boolean archive(boolean l) { return dir && side(l) != null && !side(l).isDirectory(); }

    public String relative() { return parent == null ? "" : parent.parent == null ? name : parent.relative() + "/" + name; }
    public int depth() { return parent == null ? -1 : parent.depth() + 1; }

    public long totalSize(boolean l) {
        if (!dir || archive(l)) return side(l) == null ? 0 : side(l).size();
        long s = 0;
        for (FolderNode c : children) s += c.totalSize(l);
        return s;
    }

    /** Recomputes the state of a folder from its children. */
    public void aggregate() {
        if (!dir) return;
        for (FolderNode c : children) c.aggregate();
        if (error != null) { status = Status.ERROR; return; }
        if (left == null || right == null) { status = left == null ? Status.RIGHT : Status.LEFT; return; }
        Status s = Status.SAME;
        boolean ln = false, rn = false, other = false;
        for (FolderNode c : children) {
            if (c.ignored) continue;
            switch (c.status) {
                case PENDING -> { status = Status.PENDING; return; }
                case SIMILAR -> s = Status.SIMILAR;
                case LEFT, LEFT_NEWER -> ln = true;
                case RIGHT, RIGHT_NEWER -> rn = true;
                case DIFF, ERROR -> other = true;
                default -> { }
            }
        }
        // One-directional changes keep their direction in the folder.
        status = other || ln && rn ? Status.DIFF : ln ? Status.LEFT_NEWER : rn ? Status.RIGHT_NEWER : s;
    }
}
