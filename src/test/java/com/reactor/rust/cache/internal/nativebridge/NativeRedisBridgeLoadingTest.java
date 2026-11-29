package com.reactor.rust.cache.internal.nativebridge;

import com.reactor.rust.cache.core.RedisCacheException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class NativeRedisBridgeLoadingTest {
    private static final String REST = "com.reactor.rust.bridge.NativeBridge";
    private static final String CACHE = "com.reactor.rust.cache.internal.nativebridge.NativeRedisBridge";
    private static final String CONFIG = "com.reactor.rust.cache.config.RustCacheConfig";
    private static final String CACHE_ERROR = RedisCacheException.class.getName();
    @TempDir Path directory;
    private final List<String> markers = new ArrayList<>();

    @AfterEach void clearMarkers() { markers.forEach(System::clearProperty); }

    @Test void rejectsParentDefinedRestBeforeInitialization() throws Exception {
        Fixture fixture = fixture(null, false);
        try (var parent = new URLClassLoader(new URL[]{fixture.classes().toUri().toURL()},
                     ClassLoader.getPlatformClassLoader());
             var child = new CacheLoader(new URL[0], parent)) {
            assertSame(parent, Class.forName(REST, false, child).getClassLoader());
            assertRejectedBeforeRestInit(child, fixture);
        }
    }

    @Test void rejectsSiblingContextOwnerBeforeInitialization() throws Exception {
        Fixture fixture = fixture(null, false);
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        try (var sibling = new URLClassLoader(new URL[]{fixture.classes().toUri().toURL()},
                     ClassLoader.getPlatformClassLoader());
             var owner = new CacheLoader(new URL[0], ClassLoader.getPlatformClassLoader())) {
            Thread.currentThread().setContextClassLoader(sibling);
            assertRejectedBeforeRestInit(owner, fixture);
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    @Test void sharesSameDefiningOwnerAndInitializesRestOnce() throws Exception {
        Fixture fixture = fixture(null, false);
        try (var owner = owner(fixture)) {
            assertSame(owner, Class.forName(REST, false, owner).getClassLoader());
            assertNull(System.getProperty(fixture.marker()));
            assertTrue(NativeRedisLibraryLoader.loadFrameworkNativeBridge(owner, owner));
            assertTrue(NativeRedisLibraryLoader.loadFrameworkNativeBridge(owner, owner));
            assertEquals("1", System.getProperty(fixture.marker()));
            Class.forName(CACHE, true, owner);
            assertEquals("1", System.getProperty(fixture.marker()));
        }
    }

    @Test void absentRestRemainsOptional() throws Exception {
        try (var owner = new URLClassLoader(new URL[0], ClassLoader.getPlatformClassLoader())) {
            assertFalse(NativeRedisLibraryLoader.loadFrameworkNativeBridge(owner, owner));
            assertFalse(NativeRedisLibraryLoader.loadFrameworkNativeBridge(owner, null));
        }
    }

    @Test void retainsSameOwnerInitializationFailureCause() throws Exception {
        Fixture fixture = fixture(null, true);
        try (var owner = owner(fixture)) {
            RedisCacheException error = assertThrows(RedisCacheException.class,
                    () -> NativeRedisLibraryLoader.loadFrameworkNativeBridge(owner, owner));
            assertInstanceOf(ExceptionInInitializerError.class, error.getCause());
            assertInstanceOf(IllegalStateException.class, error.getCause().getCause());
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "reactor.cache.native-loader.fixture-dir", matches = ".+")
    void genuineUnversionedLegacyReadWriteConstructorStillWorks() throws Exception {
        Fixture fixture = fixture("legacy", false);
        try (var owner = owner(fixture)) {
            assertEquals(73, createClient(owner, "read-write"));
            assertEquals("1", System.getProperty(fixture.marker()));
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "reactor.cache.native-loader.fixture-dir", matches = ".+")
    void genuineAbiOneReadWriteWorksButCannotEnableReadOnly() throws Exception {
        Fixture fixture = fixture("abi1", false);
        try (var owner = owner(fixture)) {
            assertEquals(73, createClient(owner, "read-write"));
            Throwable error = constructorFailure(owner, "read-only");
            assertEquals(CACHE_ERROR, error.getClass().getName());
            assertTrue(error.getMessage().contains("Loaded Redis ABI version: 1"));
            assertTrue(error.getMessage().contains("requires rust_hyper Redis ABI 6"));
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "reactor.cache.native-loader.fixture-dir", matches = ".+")
    void missingRedisExportsAreNotClaimedAsAbiOneAndRetainJniCause() throws Exception {
        Fixture fixture = fixture("missing", false);
        try (var owner = owner(fixture)) {
            Throwable error = constructorFailure(owner, "read-write");
            assertEquals(CACHE_ERROR, error.getClass().getName());
            assertTrue(error.getMessage().contains("reported Redis ABI: unknown"));
            assertTrue(error.getMessage().contains("Redis exports"));
            assertTrue(error.getMessage().contains("same defining classloader"));
            var cause = assertInstanceOf(UnsatisfiedLinkError.class, error.getCause());
            assertTrue(cause.getMessage().contains("nativeCreateClient"));
            assertEquals(1, cause.getSuppressed().length);
            assertTrue(cause.getSuppressed()[0].getMessage().contains("nativeAbiVersion"));
            Throwable readOnly = constructorFailure(owner, "read-only");
            assertTrue(readOnly.getMessage().contains("unknown"));
            assertFalse(readOnly.getMessage().contains("Loaded Redis ABI version: 1"));
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "reactor.cache.native-loader.fixture-dir", matches = ".+")
    void abiSixWithoutConstructorRetainsReportedAbiAndJniCause() throws Exception {
        Fixture fixture = fixture("abi6", false);
        try (var owner = owner(fixture)) {
            Throwable error = constructorFailure(owner, "read-write");
            assertEquals(CACHE_ERROR, error.getClass().getName());
            assertTrue(error.getMessage().contains("reported Redis ABI: 6"));
            var cause = assertInstanceOf(UnsatisfiedLinkError.class, error.getCause());
            assertTrue(cause.getMessage().contains("nativeCreateClientWithTopologyV4"));
            assertEquals(0, cause.getSuppressed().length);
        }
    }

    private void assertRejectedBeforeRestInit(ClassLoader owner, Fixture fixture) {
        var error = assertThrows(ExceptionInInitializerError.class, () -> Class.forName(CACHE, true, owner));
        assertEquals(CACHE_ERROR, error.getCause().getClass().getName());
        assertTrue(error.getCause().getMessage().contains("different defining classloaders"));
        assertNull(System.getProperty(fixture.marker()), "Foreign REST must not initialize or load native code");
    }

    private static Object createClient(ClassLoader owner, String mode) throws Exception {
        Class<?> bridge = Class.forName(CACHE, true, owner);
        Class<?> config = Class.forName(CONFIG, true, owner);
        Properties properties = new Properties();
        properties.setProperty("reactor.cache.redis.access-mode", mode);
        Object settings = config.getMethod("fromProperties", Properties.class).invoke(null, properties);
        return bridge.getMethod("createClient", config).invoke(null, settings);
    }

    private static Throwable constructorFailure(ClassLoader owner, String mode) {
        return assertThrows(InvocationTargetException.class, () -> createClient(owner, mode)).getCause();
    }

    private CacheLoader owner(Fixture fixture) throws Exception {
        return new CacheLoader(new URL[]{fixture.classes().toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    private Fixture fixture(String library, boolean failInitialization) throws Exception {
        String marker = "reactor.cache.loader-test." + UUID.randomUUID();
        markers.add(marker);
        Path root = Files.createDirectory(directory.resolve("fixture-" + markers.size()));
        Path source = root.resolve("com/reactor/rust/bridge/NativeBridge.java");
        Files.createDirectories(source.getParent());
        String load = "";
        if (library != null) {
            String location = System.getProperty("reactor.cache.native-loader.fixture-dir");
            assertNotNull(location, "Set reactor.cache.native-loader.fixture-dir to the four tiny JNI fixtures");
            Path binary = Path.of(location).resolve(System.mapLibraryName(library)).toAbsolutePath();
            assertTrue(Files.isRegularFile(binary), binary.toString());
            load = "System.load(\"" + binary.toString().replace("\\", "\\\\").replace("\"", "\\\"") + "\");";
        }
        Files.writeString(source, "package com.reactor.rust.bridge; public final class NativeBridge { static { "
                + "System.setProperty(\"" + marker + "\", Integer.toString(Integer.parseInt(System.getProperty(\""
                + marker + "\", \"0\")) + 1));" + load
                + (failInitialization ? "if (System.getProperty(\"" + marker
                    + "\") != null) throw new IllegalStateException(\"fixture init failure\");" : "") + " } }");
        Path classes = Files.createDirectory(root.resolve("classes"));
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "Fixture compilation requires a JDK, not a JRE");
        assertEquals(0, compiler.run(null, null, null, "--release", "21", "-proc:none", "-implicit:none",
                "-classpath", classes.toString(), "-d", classes.toString(), source.toString()));
        return new Fixture(classes, marker);
    }

    private record Fixture(Path classes, String marker) {}

    private static final class CacheLoader extends URLClassLoader {
        CacheLoader(URL[] urls, ClassLoader parent) { super(urls, parent); }

        @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
            if (!name.startsWith("com.reactor.rust.cache.")) return super.findClass(name);
            String resource = name.replace('.', '/') + ".class";
            try (InputStream input = NativeRedisBridgeLoadingTest.class.getClassLoader().getResourceAsStream(resource)) {
                if (input == null) throw new ClassNotFoundException(name);
                byte[] bytes = input.readAllBytes();
                return defineClass(name, bytes, 0, bytes.length);
            } catch (java.io.IOException error) {
                throw new ClassNotFoundException(name, error);
            }
        }
    }
}
