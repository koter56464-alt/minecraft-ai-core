package dev.mcaicore;
import java.lang.reflect.*;
import java.util.*;
import org.junit.jupiter.api.*;

/** Executes unchanged test methods with a tiny offline assertion shim (NOT JUnit 5). */
public final class OfflineCheckRunner {
    public static void main(String[] args) throws Exception {
        boolean pending = Arrays.asList(args).contains("--include-pending");
        int passed = 0, failed = 0, disabled = 0;
        for (String name : List.of("dev.mcaicore.StageAExamTest",
                "dev.mcaicore.Round2AttackTest", "dev.mcaicore.StageBContractTest", "dev.mcaicore.Round3AttackTest", "dev.mcaicore.Round5RegressionTest", "dev.mcaicore.Round5AttackTest", "dev.mcaicore.StageBStabilityTest", "dev.mcaicore.StageC1ControlManagerTest", "dev.mcaicore.StageC2SurvivalGuardTest", "dev.mcaicore.StageDPendingTest")) {
            Class<?> klass = Class.forName(name);
            Constructor<?> ctor = klass.getDeclaredConstructor();
            ctor.setAccessible(true);
            Object instance = ctor.newInstance();
            List<Method> tests = new ArrayList<>();
            for (Method m : klass.getDeclaredMethods()) if (m.isAnnotationPresent(Test.class)) tests.add(m);
            tests.sort(Comparator.comparing(Method::getName));
            for (Method m : tests) {
                Disabled dis = m.getAnnotation(Disabled.class);
                if (dis != null && !pending) {
                    disabled++;
                    System.out.printf("SKIP %s.%s: %s%n", klass.getSimpleName(), m.getName(), dis.value());
                    continue;
                }
                try {
                    m.setAccessible(true);
                    m.invoke(instance);
                    passed++;
                    System.out.printf("PASS %s.%s%n", klass.getSimpleName(), m.getName());
                } catch (InvocationTargetException ex) {
                    failed++;
                    Throwable cause = ex.getCause();
                    System.out.printf("FAIL %s.%s: %s: %s%n", klass.getSimpleName(), m.getName(),
                            cause.getClass().getSimpleName(), cause.getMessage());
                }
            }
        }
        System.out.printf("RESULT passed=%d failed=%d disabled=%d%n", passed, failed, disabled);
        if (failed != 0) System.exit(1);
    }
}
