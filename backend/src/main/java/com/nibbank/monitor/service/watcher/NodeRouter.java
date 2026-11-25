package com.nibbank.monitor.service.watcher;

import com.nibbank.monitor.entity.ServerNode;

import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Decides which registered node a file in a watch folder belongs to. Attribution is never guessed:
 * <ul>
 *   <li>a file inside a sub-folder belongs to the node named by its first folder (case-insensitive); a folder that is
 *       not a registered node gives {@code UNKNOWN_NODE};</li>
 *   <li>a file directly in the watch folder belongs to the one node whose file-name patterns (globs, from the node
 *       profile) match its lower-cased name; none gives {@code UNKNOWN_NODE}, several give {@code AMBIGUOUS_NODE}.</li>
 * </ul>
 */
public final class NodeRouter {

    public static final String UNKNOWN_NODE = "UNKNOWN_NODE";
    public static final String AMBIGUOUS_NODE = "AMBIGUOUS_NODE";

    /** Either {@code node} or a {@code reasonCode} with an operator-readable {@code detail}. */
    public record Route(ServerNode node, String reasonCode, String detail) {

        public boolean routed() {
            return node != null;
        }
    }

    private NodeRouter() {
    }

    /** @param relative the file's path relative to its watch folder */
    public static Route route(Path relative, List<ServerNode> nodes) {
        if (relative.getNameCount() > 1) {
            String folder = relative.getName(0).toString();
            for (ServerNode n : nodes) {
                if (n.getName().equalsIgnoreCase(folder)) {
                    return new Route(n, null, null);
                }
            }
            return new Route(null, UNKNOWN_NODE, "Folder '" + folder + "' is not a registered node.");
        }
        String fileName = relative.getFileName().toString().toLowerCase(Locale.ROOT);
        List<ServerNode> matches = new ArrayList<>();
        for (ServerNode n : nodes) {
            if (matchesAny(fileName, n.getFileNamePatterns())) {
                matches.add(n);
            }
        }
        if (matches.size() == 1) {
            return new Route(matches.get(0), null, null);
        }
        if (matches.isEmpty()) {
            return new Route(null, UNKNOWN_NODE,
                "No node's file-name patterns match this file; drop it into the node's sub-folder or add a pattern to the node.");
        }
        return new Route(null, AMBIGUOUS_NODE, "The file-name patterns of several nodes match this file ("
            + String.join(", ", matches.stream().map(ServerNode::getName).toList()) + "); drop it into the node's sub-folder.");
    }

    static boolean matchesAny(String lowerFileName, String patterns) {
        if (patterns == null || patterns.isBlank()) {
            return false;
        }
        Path name = Path.of(lowerFileName);
        for (String glob : patterns.split(",")) {
            String g = glob.trim();
            if (!g.isEmpty()) {
                PathMatcher m = FileSystems.getDefault().getPathMatcher("glob:" + g);
                if (m.matches(name)) {
                    return true;
                }
            }
        }
        return false;
    }
}
