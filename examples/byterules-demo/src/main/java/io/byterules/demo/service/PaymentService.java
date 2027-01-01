package io.byterules.demo.service;

import java.util.Locale;

/**
 * Demo payment service used to demonstrate audit rules and test-mode fault injection.
 */
public class PaymentService {

    /** Processes a simulated payment transfer and returns a confirmation message. */
    public String transfer(double amount, String recipient) {
        String target;
        if (recipient == null || recipient.trim().isEmpty()) {
            target = "merchant-account";
        } else {
            target = recipient.trim();
        }
        return "Transferred $" + String.format(Locale.US, "%.2f", amount) + " to " + target;
    }

    /** Performs a simulated gateway health check. */
    public String checkGatewayHealth() {
        return "Gateway healthy (HTTP 200, 12ms)";
    }
}
