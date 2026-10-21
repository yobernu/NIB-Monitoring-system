package com.nibbank.monitor.repository;

import com.nibbank.monitor.entity.ServerNode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ServerNodeRepository extends JpaRepository<ServerNode, Long> {
    Optional<ServerNode> findByName(String name);
    List<ServerNode> findAllByOrderByCreatedAtAsc();
    long countByStatus(String status);
}
