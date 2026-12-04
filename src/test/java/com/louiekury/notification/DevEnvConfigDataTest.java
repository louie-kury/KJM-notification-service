package com.louiekury.notification;

import java.io.File;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.core.env.StandardEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DevEnvConfigDataTest {

    private static final String FILE_URL = "jdbc:mysql://127.0.0.1:3306/dotenv_file";
    private static final String FILE_USER = "fake_file_user";
    private static final String FILE_PASSWORD = "fake_file_암호";
    private static final String OS_URL = "jdbc:mysql://127.0.0.1:3306/dotenv_os";
    private static final String OS_USER = "fake_os_user";
    private static final String OS_PASSWORD = "fake_os_password";
    private static final String CONFIGURATION_MARKER = "resolved-datasource=";
    private static final Map<String, String> OS_VALUES = Map.of(
        "SPRING_DATASOURCE_URL", OS_URL,
        "SPRING_DATASOURCE_USERNAME", OS_USER,
        "SPRING_DATASOURCE_PASSWORD", OS_PASSWORD);
    private static final Set<String> JVM_OPTION_VARIABLES = Set.of(
        "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS");

    @TempDir
    Path workingDirectory;

    @ParameterizedTest
    @ValueSource(strings = {"", "local", "dev"})
    @DisplayName("프로필 미지정·local·dev에서 현재 작업 디렉터리의 .env로 DB 설정을 읽는다")
    void loadsEnvFileInDevelopment(String profiles) throws Exception {
        writeEnv();

        assertEquals(settings(FILE_URL, FILE_USER, FILE_PASSWORD), resolveDataSource(profiles, Map.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod", "dev,prod", "test"})
    @DisplayName("prod·dev와 prod 조합·test에서는 현재 작업 디렉터리의 .env를 읽지 않는다")
    void ignoresEnvFileOutsideDevelopment(String profiles) throws Exception {
        writeEnv();

        assertEquals(settings(null, null, null), resolveDataSource(profiles, Map.of()));
    }

    @Test
    @DisplayName("키가 양쪽에 있으면 운영체제 환경 변수 값이 .env 값에 우선한다")
    void prefersOperatingSystemEnvironmentOverEnvFile() throws Exception {
        writeEnv();

        assertEquals(settings(OS_URL, OS_USER, OS_PASSWORD), resolveDataSource("local", OS_VALUES));
    }

    @Test
    @DisplayName(".env 파일이 없어도 기존 운영체제 환경 변수로 DB를 설정한다")
    void preservesOperatingSystemEnvironmentWithoutEnvFile() throws Exception {
        assertEquals(settings(OS_URL, OS_USER, OS_PASSWORD), resolveDataSource("", OS_VALUES));
    }

    private void writeEnv() throws Exception {
        Files.writeString(workingDirectory.resolve(".env"), """
            SPRING_DATASOURCE_URL=%s
            SPRING_DATASOURCE_USERNAME=%s
            SPRING_DATASOURCE_PASSWORD=%s
            """.formatted(FILE_URL, FILE_USER, FILE_PASSWORD), StandardCharsets.UTF_8);
    }

    private String resolveDataSource(String profiles, Map<String, String> operatingSystemValues) throws Exception {
        Path output = workingDirectory.resolve("probe.log");
        Path arguments = workingDirectory.resolve("java.args");
        String classPath = runtimeClassPath();
        // The Gradle test worker classpath can exceed Windows' command line limit.
        Files.writeString(arguments,
            "-Dfile.encoding=UTF-8\n-classpath\n\"" + classPath + "\"\n" + ConfigProbe.class.getName() + "\n");

        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Path javaExe = java.resolveSibling("java.exe");
        ProcessBuilder builder = new ProcessBuilder(Files.exists(javaExe) ? javaExe.toString() : java.toString(),
            "@" + arguments.toAbsolutePath())
            .directory(workingDirectory.toFile())
            .redirectErrorStream(true)
            .redirectOutput(output.toFile());
        var environment = builder.environment();
        environment.keySet().removeIf(key -> {
            String name = key.toUpperCase(Locale.ROOT);
            return name.startsWith("SPRING_") || JVM_OPTION_VARIABLES.contains(name);
        });
        if (!profiles.isEmpty()) {
            environment.put("SPRING_PROFILES_ACTIVE", profiles);
        }
        environment.putAll(operatingSystemValues);

        Process process = builder.start();
        try {
            assertTrue(process.waitFor(20, TimeUnit.SECONDS), "Config Data probe did not finish");
            String result = Files.readString(output, StandardCharsets.UTF_8);
            assertEquals(0, process.exitValue(), result);
            return result.lines()
                .filter(line -> line.startsWith(CONFIGURATION_MARKER))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Config Data probe produced no result: " + result));
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    private String runtimeClassPath() throws Exception {
        if (getClass().getClassLoader() instanceof URLClassLoader loader) {
            var entries = new java.util.ArrayList<Path>();
            for (var url : loader.getURLs()) {
                entries.add(Path.of(url.toURI()));
            }
            return argumentFilePaths(entries.stream());
        }
        return argumentFilePaths(Stream.of(System.getProperty("java.class.path").split(File.pathSeparator))
            .map(Path::of));
    }

    private static String argumentFilePaths(Stream<Path> paths) {
        return paths.map(path -> path.toAbsolutePath().toString().replace('\\', '/'))
            .collect(Collectors.joining(File.pathSeparator));
    }

    private static String settings(String url, String user, String password) {
        return CONFIGURATION_MARKER + url + "|" + user + "|" + password;
    }

    public static final class ConfigProbe {
        public static void main(String[] args) {
            var environment = new StandardEnvironment();
            ConfigDataEnvironmentPostProcessor.applyTo(environment);
            var datasource = Binder.get(environment).bind("spring.datasource", DataSourceProperties.class)
                .orElseGet(DataSourceProperties::new);
            String output = settings(datasource.getUrl(), datasource.getUsername(), datasource.getPassword());
            System.out.writeBytes((output + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }
}
