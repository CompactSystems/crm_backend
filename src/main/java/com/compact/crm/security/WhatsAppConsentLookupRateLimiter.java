package com.compact.crm.security;

import com.compact.crm.exception.TooManyRequestsException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

// Limits how many numbers one employee can check for WhatsApp consent, so the
// lookup cannot be used to run through large ranges of numbers. It counts
// numbers, not requests. The default allows a 5,000-row spreadsheet to be
// checked five times in ten minutes.
//
// Same trade-off as PublicLeadRateLimiter: in memory, for a single backend
// instance. A restart resets the counts, and each extra instance would count
// separately.
@Component
public class WhatsAppConsentLookupRateLimiter {

    @Value("${crm.whatsapp.consent-lookup.rate-limit.max-numbers:25000}")
    private int maxNumbers;

    @Value("${crm.whatsapp.consent-lookup.rate-limit.window-seconds:600}")
    private long windowSeconds;

    private final ConcurrentHashMap<Long, Window> windowsByEmployee = new ConcurrentHashMap<>();

    // Counts the numbers, or refuses the whole request without counting it.
    public void checkAllowed(Long employeeId, int numbers) {

        Instant now = Instant.now();

        windowsByEmployee.compute(employeeId, (id, window) -> {

            if (window == null || !now.isBefore(window.end())) {
                window = new Window(now.plusSeconds(windowSeconds), 0);
            }

            if (window.used() + numbers > maxNumbers) {
                // thrown out of compute(), which leaves the entry unchanged
                long wait = Math.max(1, Duration.between(now, window.end()).toSeconds());
                throw new TooManyRequestsException(
                        "Too many consent checks. Please wait and try again.", Math.toIntExact(wait));
            }

            return new Window(window.end(), window.used() + numbers);
        });
    }

    @Scheduled(fixedRate = 30 * 60 * 1000)
    public void evictExpiredWindows() {

        Instant now = Instant.now();

        windowsByEmployee.values().removeIf(window -> !now.isBefore(window.end()));
    }

    private record Window(Instant end, int used) {
    }
}
