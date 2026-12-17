package io.byterules.testtargets;

public final class TestTargets {

    private TestTargets() {
    }

    public interface PaymentGateway {
        String charge(String account, int amount);
    }

    public static class StripeGateway implements PaymentGateway {
        @Override
        public String charge(String account, int amount) {
            return "charged:" + account + ":" + amount;
        }
    }

    public static class AuditSampleTarget {
        public void doWork(String action) {
            // no-op
        }

        public int compute(int x) {
            return x + 1;
        }

        public static String greet(String name) {
            return "hello," + name;
        }
    }

    public static class HotReloadTargetAlpha {
        public String ping() {
            return "alpha-orig";
        }
    }

    public static class HotReloadTargetBeta {
        public String pong() {
            return "beta-orig";
        }
    }

    public static class AgentAttachTarget {
        public String value() {
            return "original";
        }
    }
}
