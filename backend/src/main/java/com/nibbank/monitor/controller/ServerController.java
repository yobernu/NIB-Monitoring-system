package com.nibbank.monitor.controller;

import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.repository.LogEntryRepository;
import com.nibbank.monitor.repository.ServerNodeRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/servers")
public class ServerController {

    private final ServerNodeRepository serverNodeRepository;
    private final LogEntryRepository logEntryRepository;

    public ServerController(ServerNodeRepository serverNodeRepository,
                            LogEntryRepository logEntryRepository) {
        this.serverNodeRepository = serverNodeRepository;
        this.logEntryRepository = logEntryRepository;
    }

    @GetMapping
    public ResponseEntity<List<ServerNode>> getAllServers() {
        List<ServerNode> servers = serverNodeRepository.findAllByOrderByCreatedAtAsc();
        // Dynamically ensure counts are fresh
        for (ServerNode s : servers) {
            long total = logEntryRepository.countByServerName(s.getName());
            s.setTotalLogCount(total);
        }
        return ResponseEntity.ok(servers);
    }

    @GetMapping("/{name}")
    public ResponseEntity<ServerNode> getServerByName(@PathVariable String name) {
        return serverNodeRepository.findByName(name)
            .map(server -> {
                server.setTotalLogCount(logEntryRepository.countByServerName(server.getName()));
                return ResponseEntity.ok(server);
            })
            .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/{name}/status")
    public ResponseEntity<ServerNode> updateServerStatus(
            @PathVariable String name,
            @RequestBody Map<String, String> body) {

        String newStatus = body.get("status");
        if (newStatus == null || (!newStatus.equals("ONLINE") && !newStatus.equals("DEGRADED") && !newStatus.equals("OFFLINE"))) {
            return ResponseEntity.badRequest().build();
        }

        return serverNodeRepository.findByName(name)
            .map(server -> {
                server.setStatus(newStatus);
                server.setLastHeartbeat(LocalDateTime.now());
                return ResponseEntity.ok(serverNodeRepository.save(server));
            })
            .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/{name}/stats")
    public ResponseEntity<Map<String, Object>> getServerStats(@PathVariable String name) {
        return serverNodeRepository.findByName(name)
            .map(server -> {
                long total = logEntryRepository.countByServerName(name);
                Map<String, Object> stats = new HashMap<>();
                stats.put("server", server);
                stats.put("totalLogs", total);
                return ResponseEntity.ok(stats);
            })
            .orElse(ResponseEntity.notFound().build());
    }
}
