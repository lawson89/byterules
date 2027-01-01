package io.byterules.demo.service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Demo service returning sample customer PII records to demonstrate exit-phase redaction rules.
 */
public class CustomerService {

    /** Returns a mutable sample customer profile map for {@code customerId}. */
    public Map<String, String> getCustomerProfile(String customerId) {
        String id;
        if (customerId == null || customerId.trim().isEmpty()) {
            id = "cust-1001";
        } else {
            id = customerId.trim();
        }
        Map<String, String> profile = new LinkedHashMap<>();
        profile.put("id", id);
        if ("cust-1002".equals(id)) {
            profile.put("name", "Bob Vance");
            profile.put("email", "bob.vance@example.com");
            profile.put("ssn", "987-65-4321");
            profile.put("tier", "ADMIN");
        } else {
            profile.put("name", "Alice Mercer");
            profile.put("email", "alice.mercer@example.com");
            profile.put("ssn", "123-45-6789");
            profile.put("tier", "GOLD");
        }
        return profile;
    }
}
