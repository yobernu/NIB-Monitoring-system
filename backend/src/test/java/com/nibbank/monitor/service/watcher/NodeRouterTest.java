package com.nibbank.monitor.service.watcher;

import com.nibbank.monitor.entity.ServerNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Folder files are routed by sub-folder or by node file-name globs, never to a default node. */
class NodeRouterTest {

    private static ServerNode node(String name, String globs) {
        ServerNode n = new ServerNode(name, name, "10.0.0.1", "PROD", "ONLINE", "X", "PIPE_DELIMITED", "test");
        n.setFileNamePatterns(globs);
        return n;
    }

    private final List<ServerNode> nodes = List.of(
        node("nib-superapp-srv01", "*superapp*"), node("nib-wso2-esb01", "*wso2*,wso2carbon.log*"),
        node("nib-t24-core01", "*t24*"), node("nib-ethswitch-gw01", null));

    @Test
    void subFolderNamesTheNode() {
        NodeRouter.Route r = NodeRouter.route(Path.of("NIB-ETHSWITCH-GW01", "2026", "11", "gateway.log"), nodes);
        assertTrue(r.routed());
        assertEquals("nib-ethswitch-gw01", r.node().getName());
    }

    @Test
    void unregisteredFolderIsUnknown() {
        NodeRouter.Route r = NodeRouter.route(Path.of("nib-new-node", "a.log"), nodes);
        assertFalse(r.routed());
        assertEquals(NodeRouter.UNKNOWN_NODE, r.reasonCode());
    }

    @Test
    @DisplayName("Flat files: exactly one node's glob must match (case-insensitive)")
    void flatFilesByGlob() {
        assertEquals("nib-wso2-esb01", NodeRouter.route(Path.of("WSO2Carbon.log.2026-11-25"), nodes).node().getName());
        assertEquals("nib-t24-core01", NodeRouter.route(Path.of("t24_cob.log.gz"), nodes).node().getName());
        assertEquals(NodeRouter.UNKNOWN_NODE, NodeRouter.route(Path.of("gateway.log"), nodes).reasonCode(),
            "no default node: a file nobody claims is rejected");
        NodeRouter.Route both = NodeRouter.route(Path.of("superapp-to-t24.log"), nodes);
        assertEquals(NodeRouter.AMBIGUOUS_NODE, both.reasonCode());
        assertTrue(both.detail().contains("nib-superapp-srv01") && both.detail().contains("nib-t24-core01"));
    }

    @Test
    void globSyntax() {
        assertTrue(NodeRouter.matchesAny("app-01.log", "app-0?.log"));
        assertTrue(NodeRouter.matchesAny("app-7.log", "app-[0-9].log"));
        assertFalse(NodeRouter.matchesAny("app-x.log", "app-[0-9].log"));
        assertFalse(NodeRouter.matchesAny("anything.log", null));
    }
}
