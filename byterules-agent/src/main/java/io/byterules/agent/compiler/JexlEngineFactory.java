package io.byterules.agent.compiler;

import org.apache.commons.jexl3.JexlArithmetic;
import org.apache.commons.jexl3.JexlBuilder;
import org.apache.commons.jexl3.JexlEngine;
import org.apache.commons.jexl3.introspection.JexlPermissions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class JexlEngineFactory {

    private static final int DEFAULT_CACHE_SIZE = 512;
    private static final String BOOTSTRAP_PERMISSION = "io.byterules.bootstrap.*";
    private static final String BOOTSTRAP_HELPERS_PERMISSION = "io.byterules.bootstrap.helpers.*";

    private JexlEngineFactory() {
    }

    public static JexlEngine createDefaultEngine() {
        return createEngine();
    }

    public static JexlEngine createEngine(List<String> extraPermissions) {
        if (extraPermissions == null || extraPermissions.isEmpty()) {
            return createDefaultEngine();
        }
        return createEngine(extraPermissions.toArray(new String[0]));
    }

    public static JexlEngine createEngine(String... extraPermissions) {
        List<String> permissionsList = new ArrayList<>();
        permissionsList.add(BOOTSTRAP_PERMISSION);
        permissionsList.add(BOOTSTRAP_HELPERS_PERMISSION);
        if (extraPermissions != null) {
            for (String extra : extraPermissions) {
                if (extra != null && !extra.trim().isEmpty()) {
                    permissionsList.add(extra.trim());
                }
            }
        }
        Collections.sort(permissionsList);
        JexlPermissions permissions = JexlPermissions.RESTRICTED.compose(
                permissionsList.toArray(new String[0]));

        return new JexlBuilder()
                .cache(DEFAULT_CACHE_SIZE)
                .arithmetic(new JexlArithmetic(false))
                .strict(true)
                .safe(false)
                .silent(false)
                .permissions(permissions)
                .create();
    }
}
