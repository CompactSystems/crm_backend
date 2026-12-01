package com.compact.crm.service.prospect;

import com.compact.crm.entity.ProspectIdentityLock;
import com.compact.crm.repository.ProspectIdentityLockRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

// Striped locking for the prospect import: each contact identifier hashes to one
// of STRIPES fixed rows. Rows sharing an identifier take the same lock, so the
// "is this person already there?" check and the insert cannot interleave;
// unrelated rows almost always use different rows and do not wait.
@Service
@RequiredArgsConstructor
public class ProspectIdentityLocks {

    public static final int STRIPES = 256;

    private final ProspectIdentityLockRepository repository;

    // Held until the caller's transaction ends.
    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(Collection<String> identityKeys) {

        TreeSet<Integer> stripes = new TreeSet<>();
        identityKeys.forEach(key -> stripes.add(Math.floorMod(key.hashCode(), STRIPES)));

        if (stripes.isEmpty()) {
            return;
        }

        List<ProspectIdentityLock> locked = repository.lockAll(stripes);

        if (locked.size() != stripes.size()) {
            // never continue unprotected
            throw new IllegalStateException("Prospect import lock rows are missing.");
        }
    }
}
