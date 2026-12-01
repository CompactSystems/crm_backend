package com.compact.crm.config;

import com.compact.crm.entity.ProspectIdentityLock;
import com.compact.crm.repository.ProspectIdentityLockRepository;
import com.compact.crm.service.prospect.ProspectIdentityLocks;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

// Migration V22 creates the prospect import lock rows; this adds any that are
// missing (e.g. a schema built by Hibernate alone), like the other seeders.
@Component
@RequiredArgsConstructor
public class ProspectIdentityLockSeeder implements CommandLineRunner {

    private final ProspectIdentityLockRepository repository;

    @Override
    public void run(String... args) {

        Set<Integer> existing = new HashSet<>();
        repository.findAll().forEach(l -> existing.add(l.getId()));

        List<ProspectIdentityLock> missing = IntStream.range(0, ProspectIdentityLocks.STRIPES)
                .filter(i -> !existing.contains(i))
                .mapToObj(ProspectIdentityLock::new)
                .toList();

        if (!missing.isEmpty()) {
            repository.saveAll(missing);
        }
    }
}
