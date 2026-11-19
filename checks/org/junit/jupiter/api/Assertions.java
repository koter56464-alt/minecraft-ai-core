package org.junit.jupiter.api;
import java.util.Objects;
/** Small assertion shim ONLY for the portable offline check. NOT the JUnit runtime. */
public final class Assertions {
    private Assertions() {}
    private static void fail(String msg) { throw new AssertionError(msg); }
    public static void assertTrue(boolean x) { assertTrue(x, "expected true"); }
    public static void assertTrue(boolean x, String msg) { if (!x) fail(msg); }
    public static void assertFalse(boolean x) { assertFalse(x, "expected false"); }
    public static void assertFalse(boolean x, String msg) { if (x) fail(msg); }
    public static void assertNull(Object x) { assertNull(x, "expected null, got: " + x); }
    public static void assertNull(Object x, String msg) { if (x != null) fail(msg); }
    public static void assertNotNull(Object x) { assertNotNull(x, "expected non-null"); }
    public static void assertNotNull(Object x, String msg) { if (x == null) fail(msg); }
    public static void assertEquals(Object a, Object b) { assertEquals(a,b,"expected <" + a + ">, got <" + b + ">"); }
    public static void assertEquals(Object a, Object b, String msg) { if (!Objects.equals(a,b)) fail(msg + " (expected " + a + ", got " + b + ")"); }
    public static void assertNotEquals(Object a, Object b) { if (Objects.equals(a,b)) fail("not expected " + a); }
    @FunctionalInterface public interface ThrowingSupplier<T> { T get() throws Throwable; }
    public static <T> T assertDoesNotThrow(ThrowingSupplier<T> supplier) {
        try { return supplier.get(); } catch (Throwable t) { throw new AssertionError("Expected no throw",t); }
    }
}
