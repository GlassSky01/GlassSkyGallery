package org.gradle.wrapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class GradleWrapperMain {
    private GradleWrapperMain() {
    }

    public static void main(String[] args) throws Exception {
        Path appHome = locateAppHome();
        Properties properties = loadWrapperProperties(appHome);
        WrapperConfig config = WrapperConfig.from(properties);

        Path distributionZip = resolveBaseDir(config.zipStoreBase).resolve(config.zipStorePath).resolve(fileNameOf(config.distributionUrl));
        Path distributionDir = resolveBaseDir(config.distributionBase).resolve(config.distributionPath);
        Files.createDirectories(distributionZip.getParent());
        Files.createDirectories(distributionDir);

        Path gradleHome = findExtractedGradleHome(distributionDir, config.distributionUrl);
        if (gradleHome == null) {
            if (Files.notExists(distributionZip)) {
                download(config.distributionUrl, distributionZip, config.networkTimeoutMillis);
            }
            gradleHome = unzipDistribution(distributionZip, distributionDir);
        }

        int exitCode = runGradle(appHome, gradleHome, args);
        System.exit(exitCode);
    }

    private static Path locateAppHome() throws Exception {
        URI location = GradleWrapperMain.class.getProtectionDomain().getCodeSource().getLocation().toURI();
        Path jarPath = Paths.get(location);
        return jarPath.getParent().getParent().getParent();
    }

    private static Properties loadWrapperProperties(Path appHome) throws IOException {
        Path propertiesPath = appHome.resolve("gradle").resolve("wrapper").resolve("gradle-wrapper.properties");
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(propertiesPath)) {
            properties.load(input);
        }
        return properties;
    }

    private static Path resolveBaseDir(String base) {
        if ("PROJECT".equalsIgnoreCase(base)) {
            return locateUserDir().resolve(".gradle");
        }
        if ("GRADLE_USER_HOME".equalsIgnoreCase(base)) {
            String env = System.getenv("GRADLE_USER_HOME");
            if (env != null && !env.isBlank()) {
                return Paths.get(env);
            }
            return locateUserDir().resolve(".gradle");
        }
        return locateUserDir().resolve(".gradle");
    }

    private static Path locateUserDir() {
        return Paths.get(System.getProperty("user.home"));
    }

    private static String fileNameOf(String url) {
        int slash = url.lastIndexOf('/');
        return slash >= 0 ? url.substring(slash + 1) : url;
    }

    private static Path findExtractedGradleHome(Path distributionDir, String distributionUrl) throws IOException {
        String zipName = fileNameOf(distributionUrl);
        String expectedRoot = zipName.replaceFirst("\\.zip$", "");
        String suffix = expectedRoot.endsWith("-bin") ? expectedRoot.substring(0, expectedRoot.length() - 4) : expectedRoot;
        if (Files.notExists(distributionDir)) {
            return null;
        }
        try (var paths = Files.list(distributionDir)) {
            return paths
                .filter(Files::isDirectory)
                .filter(path -> path.getFileName().toString().startsWith(suffix))
                .filter(GradleWrapperMain::containsGradleExecutable)
                .findFirst()
                .orElse(null);
        }
    }

    private static boolean containsGradleExecutable(Path path) {
        Path direct = path.resolve("bin").resolve(isWindows() ? "gradle.bat" : "gradle");
        if (Files.isRegularFile(direct)) {
            return true;
        }
        Path nested = path.getParent() == null ? null : path.resolve(path.getFileName().toString()).resolve("bin").resolve(isWindows() ? "gradle.bat" : "gradle");
        return nested != null && Files.isRegularFile(nested);
    }

    private static void download(String distributionUrl, Path zipPath, int timeoutMillis) throws Exception {
        URI uri = URI.create(distributionUrl);
        if ("file".equalsIgnoreCase(uri.getScheme())) {
            Files.copy(Paths.get(uri), zipPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return;
        }
        try {
            HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofMillis(timeoutMillis))
                .build();
            HttpRequest request = HttpRequest.newBuilder(uri)
                .GET()
                .timeout(Duration.ofMillis(timeoutMillis * 6L))
                .build();
            HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(zipPath));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IOException("下载 Gradle 发行包失败，HTTP " + response.statusCode());
            }
        } catch (Exception error) {
            if (isWindows()) {
                try {
                    downloadWithPowerShell(distributionUrl, zipPath);
                } catch (Exception powerShellError) {
                    downloadWithCurl(distributionUrl, zipPath);
                }
            } else {
                throw error;
            }
        }
    }

    private static void downloadWithPowerShell(String distributionUrl, Path zipPath) throws Exception {
        String escapedUrl = distributionUrl.replace("'", "''");
        String escapedTarget = zipPath.toAbsolutePath().toString().replace("'", "''");
        List<String> command = List.of(
            "powershell.exe",
            "-NoProfile",
            "-Command",
            "[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12; " +
                "Invoke-WebRequest -UseBasicParsing -Uri '" + escapedUrl + "' -OutFile '" + escapedTarget + "'"
        );
        Process process = new ProcessBuilder(command)
            .inheritIO()
            .start();
        int exitCode = process.waitFor();
        if (exitCode != 0 || Files.notExists(zipPath)) {
            throw new IOException("PowerShell 下载 Gradle 发行包失败，退出码 " + exitCode);
        }
    }

    private static void downloadWithCurl(String distributionUrl, Path zipPath) throws Exception {
        List<String> command = List.of(
            "curl.exe",
            "--fail",
            "--location",
            "--output",
            zipPath.toAbsolutePath().toString(),
            distributionUrl
        );
        Process process = new ProcessBuilder(command)
            .inheritIO()
            .start();
        int exitCode = process.waitFor();
        if (exitCode != 0 || Files.notExists(zipPath)) {
            throw new IOException("curl 下载 Gradle 发行包失败，退出码 " + exitCode);
        }
    }

    private static Path unzipDistribution(Path zipPath, Path destinationDir) throws IOException {
        Path extractedRoot = null;
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(zipPath))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String normalizedEntryName = entry.getName().replace('\\', '/');
                Path target = destinationDir.resolve(normalizedEntryName).normalize();
                if (!target.startsWith(destinationDir)) {
                    throw new IOException("压缩包条目越界: " + normalizedEntryName);
                }
                if (extractedRoot == null) {
                    String firstSegment = normalizedEntryName.split("/")[0];
                    if (!firstSegment.isBlank()) {
                        extractedRoot = destinationDir.resolve(firstSegment);
                    }
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    try (OutputStream output = Files.newOutputStream(target)) {
                        zip.transferTo(output);
                    }
                }
                zip.closeEntry();
            }
        }
        if (extractedRoot == null) {
            throw new IOException("Gradle 发行包内容为空");
        }
        if (!isWindows()) {
            markExecutable(extractedRoot.resolve("bin"));
        }
        return extractedRoot;
    }

    private static void markExecutable(Path binDir) throws IOException {
        if (Files.notExists(binDir)) {
            return;
        }
        Files.walkFileTree(binDir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                file.toFile().setExecutable(true, false);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static int runGradle(Path appHome, Path gradleHome, String[] args) throws Exception {
        Path executable = gradleHome.resolve("bin").resolve(isWindows() ? "gradle.bat" : "gradle");
        List<String> command = new ArrayList<>();
        command.add(executable.toString());
        for (String arg : args) {
            command.add(arg);
        }
        Process process = new ProcessBuilder(command)
            .directory(appHome.toFile())
            .inheritIO()
            .start();
        return process.waitFor();
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static final class WrapperConfig {
        private final String distributionBase;
        private final String distributionPath;
        private final String distributionUrl;
        private final int networkTimeoutMillis;
        private final String zipStoreBase;
        private final String zipStorePath;

        private WrapperConfig(
            String distributionBase,
            String distributionPath,
            String distributionUrl,
            int networkTimeoutMillis,
            String zipStoreBase,
            String zipStorePath
        ) {
            this.distributionBase = distributionBase;
            this.distributionPath = distributionPath;
            this.distributionUrl = distributionUrl;
            this.networkTimeoutMillis = networkTimeoutMillis;
            this.zipStoreBase = zipStoreBase;
            this.zipStorePath = zipStorePath;
        }

        private static WrapperConfig from(Properties properties) {
            return new WrapperConfig(
                required(properties, "distributionBase"),
                required(properties, "distributionPath"),
                required(properties, "distributionUrl"),
                Integer.parseInt(properties.getProperty("networkTimeout", "10000")),
                required(properties, "zipStoreBase"),
                required(properties, "zipStorePath")
            );
        }

        private static String required(Properties properties, String key) {
            String value = properties.getProperty(key);
            if (value == null || value.isBlank()) {
                throw new IllegalStateException("缺少 Wrapper 配置: " + key);
            }
            return value.trim();
        }
    }
}
