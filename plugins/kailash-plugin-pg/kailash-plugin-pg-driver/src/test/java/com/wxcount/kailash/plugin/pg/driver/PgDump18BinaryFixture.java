/*
 * Copyright (c) 2026 Yiting Qiang
 * SPDX-License-Identifier: BUSL-1.1
 */
package com.wxcount.kailash.plugin.pg.driver;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.concurrent.TimeUnit;

public final class PgDump18BinaryFixture {

  private static final String PGDG_POOL =
      "https://apt.postgresql.org/pub/repos/apt/pool/main/p/postgresql-18/";

  private static final String VARIANT = "pgdg12";

  private static final String CLIENT_MAJOR = "18";

  private static final java.util.regex.Pattern DEB_NAME_RE =
      java.util.regex.Pattern.compile(
          "\\b(libpq5|postgresql-client-18)_"
              + CLIENT_MAJOR
              + "\\.(\\d+)-(\\d+)\\."
              + VARIANT
              + "\\+(\\d+)_amd64\\.deb");

  private static final String UNPACKED_BINARY = "usr/lib/postgresql/18/bin/pg_dump";

  private static final String UNPACKED_LIB_DIR = "usr/lib/x86_64-linux-gnu";

  private static final String WRAPPER_NAME = "pg-dump-18.sh";

  private static final int DOWNLOAD_TIMEOUT_MS = 120_000;

  private static volatile String wrapperPath;

  private PgDump18BinaryFixture() {}

  public static synchronized String bootstrap() {
    if (wrapperPath != null) {
      return wrapperPath;
    }
    Path dir = toolsDir().resolve("pg-client-18");
    Path realBinary = dir.resolve(UNPACKED_BINARY);
    Path wrapper = dir.resolve(WRAPPER_NAME);
    try {
      if (!Files.isRegularFile(realBinary)) {
        downloadAndUnpack(dir);
      }
      if (!Files.isRegularFile(wrapper)) {
        writeWrapper(wrapper, dir);
      }
    } catch (IOException | InterruptedException e) {
      if (e instanceof InterruptedException interrupted) {
        Thread.currentThread().interrupt();
      }
      throw new IllegalStateException(
          "[pg-dump-18-fixture] bootstrap failed: "
              + e.getMessage()
              + " — manual fix: list "
              + PGDG_POOL
              + ", download a libpq5_*."
              + VARIANT
              + "+*_amd64.deb and a postgresql-client-18_*."
              + VARIANT
              + "+*_amd64.deb and unpack with 'dpkg-deb -x <deb> "
              + dir.toAbsolutePath()
              + "'",
          e);
    }
    wrapperPath = wrapper.toAbsolutePath().toString();
    return wrapperPath;
  }

  private static Path toolsDir() {
    Path cwd = Path.of("").toAbsolutePath();
    for (Path dir = cwd; dir != null; dir = dir.getParent()) {
      if (Files.exists(dir.resolve(".git"))) {
        return dir.resolve("tools");
      }
    }
    throw new IllegalStateException(
        "[pg-dump-18-fixture] repo root not found from " + cwd + " (no .git ancestor)");
  }

  private static void downloadAndUnpack(Path dir) throws IOException, InterruptedException {
    String[] debs = resolveLatestDebs();
    Files.createDirectories(dir);
    unpack(dir, download(dir, debs[0]));
    unpack(dir, download(dir, debs[1]));
  }

  private static String[] resolveLatestDebs() throws IOException {
    String listing = fetchText(PGDG_POOL);
    String libpq = pickLatest(listing, "libpq5");
    String client = pickLatest(listing, "postgresql-client-18");
    if (libpq == null || client == null) {
      throw new IOException(
          "no stable "
              + VARIANT
              + " build in PGDG pool listing for "
              + (libpq == null ? "libpq5" : "postgresql-client-18")
              + " (client major "
              + CLIENT_MAJOR
              + ") — pool layout or variant naming changed? inspect "
              + PGDG_POOL);
    }
    return new String[] {libpq, client};
  }

  private static String pickLatest(String listing, String pkg) {
    java.util.regex.Matcher matcher = DEB_NAME_RE.matcher(listing);
    String best = null;
    int[] bestVersion = null;
    while (matcher.find()) {
      if (!matcher.group(1).equals(pkg)) {
        continue;
      }
      int[] version = {
        Integer.parseInt(matcher.group(2)),
        Integer.parseInt(matcher.group(3)),
        Integer.parseInt(matcher.group(4)),
      };
      if (bestVersion == null || compareVersions(version, bestVersion) > 0) {
        bestVersion = version;
        best = matcher.group(0);
      }
    }
    return best;
  }

  private static int compareVersions(int[] a, int[] b) {
    for (int i = 0; i < a.length; i++) {
      if (a[i] != b[i]) {
        return Integer.compare(a[i], b[i]);
      }
    }
    return 0;
  }

  private static String fetchText(String url) throws IOException {
    try {
      return readUrl(url, null);
    } catch (IOException direct) {
      String httpProxy = System.getenv("HTTP_PROXY");
      if (httpProxy == null || httpProxy.isBlank()) {
        throw direct;
      }
      URI uri = URI.create(httpProxy);
      return readUrl(
          url, new Proxy(Proxy.Type.HTTP, new InetSocketAddress(uri.getHost(), uri.getPort())));
    }
  }

  private static String readUrl(String url, Proxy proxy) throws IOException {
    HttpURLConnection connection =
        (HttpURLConnection) new URL(url).openConnection(proxy == null ? Proxy.NO_PROXY : proxy);
    connection.setConnectTimeout(30_000);
    connection.setReadTimeout(60_000);
    int code = connection.getResponseCode();
    if (code != HttpURLConnection.HTTP_OK) {
      throw new IOException(
          "HTTP " + code + " for " + url + (proxy == null ? " (direct)" : " (via proxy)"));
    }
    try (InputStream in = connection.getInputStream()) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } finally {
      connection.disconnect();
    }
  }

  private static Path download(Path dir, String debName) throws IOException {
    Path target = dir.resolve(debName);
    if (Files.isRegularFile(target) && Files.size(target) > 0) {
      return target;
    }
    String url = PGDG_POOL + debName;
    try {
      downloadTo(url, target, null);
    } catch (IOException direct) {
      String httpProxy = System.getenv("HTTP_PROXY");
      if (httpProxy == null || httpProxy.isBlank()) {
        throw direct;
      }
      URI uri = URI.create(httpProxy);
      downloadTo(
          url,
          target,
          new Proxy(Proxy.Type.HTTP, new InetSocketAddress(uri.getHost(), uri.getPort())));
    }
    return target;
  }

  private static void downloadTo(String url, Path target, Proxy proxy) throws IOException {
    HttpURLConnection connection =
        (HttpURLConnection) new URL(url).openConnection(proxy == null ? Proxy.NO_PROXY : proxy);
    connection.setConnectTimeout(30_000);
    connection.setReadTimeout(DOWNLOAD_TIMEOUT_MS);
    int code = connection.getResponseCode();
    if (code != HttpURLConnection.HTTP_OK) {
      throw new IOException(
          "HTTP " + code + " for " + url + (proxy == null ? " (direct)" : " (via proxy)"));
    }
    try (InputStream in = connection.getInputStream()) {
      Files.copy(in, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    } finally {
      connection.disconnect();
    }
  }

  private static void unpack(Path dir, Path deb) throws IOException, InterruptedException {
    Path dpkgDeb = Path.of("/usr/bin/dpkg-deb");
    if (!Files.isExecutable(dpkgDeb)) {
      throw new IOException(
          "dpkg-deb not available at /usr/bin/dpkg-deb (needed to unpack "
              + deb.getFileName()
              + ")");
    }
    Process process =
        new ProcessBuilder(List.of(dpkgDeb.toString(), "-x", deb.toString(), dir.toString()))
            .redirectErrorStream(true)
            .start();
    boolean finished = process.waitFor(120, TimeUnit.SECONDS);
    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    if (!finished) {
      process.destroyForcibly();
      throw new IOException("dpkg-deb -x timed out for " + deb.getFileName());
    }
    if (process.exitValue() != 0) {
      throw new IOException(
          "dpkg-deb -x failed for "
              + deb.getFileName()
              + " (exit "
              + process.exitValue()
              + "): "
              + output.trim());
    }
  }

  private static void writeWrapper(Path wrapper, Path dir) throws IOException {
    String libDir = dir.resolve(UNPACKED_LIB_DIR).toAbsolutePath().toString();
    String binary = dir.resolve(UNPACKED_BINARY).toAbsolutePath().toString();
    String script =
        "#!/bin/sh\n"
            + "# kailash IT/UT fixture wrapper (generated by PgDump18BinaryFixture - do not edit):\n"
            + "# pg_dump 18 unpacked from PGDG bookworm deb, libpq from the same tree.\n"
            + "export LD_LIBRARY_PATH=\""
            + libDir
            + "${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}\"\n"
            + "exec \""
            + binary
            + "\" \"$@\"\n";
    Files.writeString(wrapper, script, StandardCharsets.UTF_8);
    Files.setPosixFilePermissions(wrapper, PosixFilePermissions.fromString("rwxr-xr-x"));
  }
}
