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

    public static class OverloadAndPhaseTarget {
        private final String label;

        public OverloadAndPhaseTarget() {
            this.label = "empty";
        }

        public OverloadAndPhaseTarget(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }

        public String process(String input) {
            return "one:" + input;
        }

        public String process(String input, int count) {
            return "two:" + input + ":" + count;
        }

        public String fail(String message) {
            throw new IllegalStateException(message);
        }
    }
}
