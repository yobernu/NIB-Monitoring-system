package com.nibbank.monitor.service.watcher;

/** Published when an administrator registers a node; the watcher creates the node's drop folder. */
public record NodeRegisteredEvent(String nodeName) {
}
