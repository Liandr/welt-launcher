package com.welt.launcher;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;

/**
 * The second opinion on certificates, against local TLS servers with certificates made by keytool:
 * a chain to a bundled root is accepted, everything else is refused. One kind of server keeps a
 * certificate per key type, each under an intermediate authority of its own, and hands out the one
 * that suits the cipher suites of the client, as the video servers of large sites do.
 */
public final class VideoTrustTest {
    private static final String PASSWORD = "changeit";
    private static int checks;
    private static File folder;

    private static void check(boolean result, String message) {
        checks++;
        if (!result) throw new AssertionError(message);
    }

    private static void keytool(String... arguments) throws Exception {
        ArrayList<String> command = new ArrayList<String>();
        command.add(new File(System.getProperty("java.home"), "bin/keytool").getPath());
        for (String argument : arguments) command.add(argument);
        Process process = new ProcessBuilder(command).directory(folder).redirectErrorStream(true).start();
        byte[] buffer = new byte[4096];
        StringBuilder output = new StringBuilder();
        InputStream in = process.getInputStream();
        for (int n; (n = in.read(buffer)) > 0; ) output.append(new String(buffer, 0, n, StandardCharsets.UTF_8));
        if (process.waitFor() != 0) throw new AssertionError("keytool " + arguments[0] + " failed: " + output);
    }

    /** A key pair of the given type, "EC" or "RSA", with a self-signed certificate until a reply replaces it. */
    private static void pair(String algorithm, String alias, String name, String... more) throws Exception {
        ArrayList<String> arguments = new ArrayList<String>(Arrays.asList("-genkeypair", "-alias", alias, "-dname", "CN=" + name,
                "-validity", "30", "-keystore", name + ".p12", "-storetype", "PKCS12", "-storepass", PASSWORD, "-keypass", PASSWORD));
        arguments.addAll(Arrays.asList("RSA".equals(algorithm) ? new String[]{"-keyalg", "RSA", "-keysize", "2048"}
                : new String[]{"-keyalg", "EC", "-groupname", "secp256r1"}));
        arguments.addAll(Arrays.asList(more));
        keytool(arguments.toArray(new String[0]));
    }

    private static void root(String name) throws Exception { root(name, "EC"); }

    private static void root(String name, String algorithm) throws Exception {
        pair(algorithm, "root", name, "-ext", "bc:c=ca:true", "-ext", "ku:c=keyCertSign,cRLSign");
        keytool("-exportcert", "-alias", "root", "-keystore", name + ".p12", "-storepass", PASSWORD, "-rfc",
                "-file", name + ".pem");
    }

    /**
     * A server key store as a large site has it: a certificate for localhost from an intermediate
     * authority of the given root, with the whole chain. The authority is left in name + "-ca".
     */
    private static void chained(String name, String algorithm, String anchor) throws Exception {
        String authority = name + "-ca", store = authority + ".p12";
        pair(algorithm, "root", authority, "-ext", "bc:c=ca:true");
        keytool("-certreq", "-alias", "root", "-keystore", store, "-storepass", PASSWORD, "-file", authority + ".csr");
        keytool("-gencert", "-alias", "root", "-keystore", anchor + ".p12", "-storepass", PASSWORD, "-infile", authority + ".csr",
                "-outfile", authority + ".pem", "-ext", "bc:c=ca:true,pathlen:0", "-ext", "ku:c=keyCertSign,cRLSign",
                "-validity", "30", "-rfc");
        keytool("-importcert", "-alias", "anchor", "-keystore", store, "-storepass", PASSWORD, "-file", anchor + ".pem",
                "-noprompt");
        keytool("-importcert", "-alias", "root", "-keystore", store, "-storepass", PASSWORD, "-file", authority + ".pem");
        issue(name, algorithm, authority, anchor);
    }

    /** One more certificate for localhost from an intermediate authority made by chained(). */
    private static void issue(String name, String algorithm, String authority, String anchor) throws Exception {
        String store = name + ".p12";
        pair(algorithm, "leaf", name);
        keytool("-certreq", "-alias", "leaf", "-keystore", store, "-storepass", PASSWORD, "-file", name + ".csr");
        keytool("-gencert", "-alias", "root", "-keystore", authority + ".p12", "-storepass", PASSWORD, "-infile", name + ".csr",
                "-outfile", name + ".pem", "-ext", "san=dns:localhost", "-ext", "eku=serverAuth", "-validity", "30", "-rfc");
        keytool("-importcert", "-alias", "anchor", "-keystore", store, "-storepass", PASSWORD, "-file", anchor + ".pem",
                "-noprompt");
        keytool("-importcert", "-alias", "middle", "-keystore", store, "-storepass", PASSWORD, "-file", authority + ".pem",
                "-noprompt");
        keytool("-importcert", "-alias", "leaf", "-keystore", store, "-storepass", PASSWORD, "-file", name + ".pem");
    }

    /** A server key store: a certificate for the given names, issued by the given root. */
    private static void leaf(String name, String issuer, String names) throws Exception { leaf(name, issuer, names, "-0d"); }

    /** @param start when the certificate begins, as keytool takes it; it lasts thirty days */
    private static void leaf(String name, String issuer, String names, String start) throws Exception {
        String store = name + ".p12";
        keytool("-genkeypair", "-alias", "leaf", "-keyalg", "EC", "-groupname", "secp256r1", "-dname", "CN=" + name,
                "-validity", "30", "-keystore", store, "-storetype", "PKCS12", "-storepass", PASSWORD, "-keypass", PASSWORD);
        keytool("-certreq", "-alias", "leaf", "-keystore", store, "-storepass", PASSWORD, "-file", name + ".csr");
        keytool("-gencert", "-alias", "root", "-keystore", issuer + ".p12", "-storepass", PASSWORD, "-infile", name + ".csr",
                "-outfile", name + ".pem", "-ext", "san=" + names, "-ext", "eku=serverAuth", "-startdate", start,
                "-validity", "30", "-rfc");
        keytool("-importcert", "-alias", "root", "-keystore", store, "-storepass", PASSWORD, "-file", issuer + ".pem",
                "-noprompt");
        keytool("-importcert", "-alias", "leaf", "-keystore", store, "-storepass", PASSWORD, "-file", name + ".pem");
    }

    private static KeyStore store(String name) throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        InputStream in = new FileInputStream(new File(folder, name + ".p12"));
        try { store.load(in, PASSWORD.toCharArray()); } finally { in.close(); }
        return store;
    }

    private static byte[] certificate(String name) throws Exception { return store(name).getCertificate("leaf").getEncoded(); }

    /** The keys and chains of two server key stores in one, for a server with a certificate per key type. */
    private static KeyStore both(String one, String other) throws Exception {
        KeyStore joined = KeyStore.getInstance("PKCS12");
        joined.load(null, null);
        for (String name : new String[]{one, other}) {
            KeyStore source = store(name);
            joined.setKeyEntry(name, source.getKey("leaf", PASSWORD.toCharArray()), PASSWORD.toCharArray(),
                    source.getCertificateChain("leaf"));
        }
        return joined;
    }

    /** Answers every connection with an empty page and counts the completed handshakes. */
    private static final class Server implements Runnable {
        final SSLServerSocket socket;
        final AtomicInteger handshakes = new AtomicInteger();
        Server(String keys) throws Exception { this(keys, store(keys), null); }

        /**
         * @param preferred "_RSA_" or "_ECDSA_" for a server with a certificate per key type: it speaks
         *                  TLS 1.2 only, where the cipher suite decides which certificate is served, and
         *                  takes the first suite of its own order that the client offers, these first
         */
        Server(String label, KeyStore keys, String preferred) throws Exception {
            KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            factory.init(keys, PASSWORD.toCharArray());
            SSLContext tls = SSLContext.getInstance("TLS");
            tls.init(factory.getKeyManagers(), null, null);
            socket = (SSLServerSocket) tls.getServerSocketFactory().createServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
            if (preferred != null) {
                ArrayList<String> order = new ArrayList<String>(), others = new ArrayList<String>();
                for (String suite : socket.getSupportedCipherSuites()) {
                    if (suite.startsWith("TLS_ECDHE_") && suite.contains("_GCM_")) (suite.contains(preferred) ? order : others).add(suite);
                }
                if (order.isEmpty() || others.isEmpty()) throw new AssertionError("no cipher suites for both key types");
                order.addAll(others);
                SSLParameters parameters = socket.getSSLParameters();
                parameters.setProtocols(new String[]{"TLSv1.2"});
                parameters.setCipherSuites(order.toArray(new String[0]));
                parameters.setUseCipherSuitesOrder(true);
                socket.setSSLParameters(parameters);
            }
            Thread thread = new Thread(this, "test-tls-" + label);
            thread.setDaemon(true);
            thread.start();
        }
        int port() { return socket.getLocalPort(); }
        @Override public void run() {
            while (!socket.isClosed()) {
                try {
                    SSLSocket client = (SSLSocket) socket.accept();
                    try {
                        client.setSoTimeout(5000);
                        client.startHandshake();
                        handshakes.incrementAndGet();
                        InputStream in = client.getInputStream();
                        int matched = 0;
                        for (int b; matched < 4 && (b = in.read()) >= 0; ) {
                            matched = b == "\r\n\r\n".charAt(matched) ? matched + 1 : b == '\r' ? 1 : 0;
                        }
                        OutputStream out = client.getOutputStream();
                        out.write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                        out.flush();
                    } catch (Exception refusedByClient) {
                        // A client that rejects the certificate drops the connection: expected in this test.
                    } finally {
                        client.close();
                    }
                } catch (Exception closed) {
                    return;
                }
            }
        }
    }

    private static boolean verify(VideoTrust trust, int port, byte[] leaf) {
        try {
            return trust.verify("localhost", port, leaf);
        } catch (Exception refused) {
            return false;
        }
    }

    private static Boolean ask(VideoTrust trust, String address, byte[] leaf) throws Exception {
        final CountDownLatch answered = new CountDownLatch(1);
        final Boolean[] verdict = new Boolean[1];
        trust.check(address, leaf, new VideoTrust.Verdict() {
            @Override public void result(boolean trusted, String reason) {
                verdict[0] = trusted;
                answered.countDown();
            }
        });
        check(answered.await(20, TimeUnit.SECONDS), "a verdict arrives for " + address);
        return verdict[0];
    }

    public static void main(String[] args) throws Exception {
        folder = Files.createTempDirectory("video-trust").toFile();
        root("known");
        root("known2", "RSA");
        root("unknown");
        leaf("site", "known", "dns:localhost,ip:127.0.0.1");
        leaf("twin", "known", "dns:localhost");
        leaf("stranger", "unknown", "dns:localhost");
        leaf("elsewhere", "known", "dns:other.example");
        leaf("expired", "known", "dns:localhost", "-40d");
        leaf("early", "known", "dns:localhost", "+2d");
        leaf("wild", "known", "dns:*.example.test,dns:plain.test");

        // The bundle is a PEM file with names between the certificates, like the one in the APK.
        final byte[] bundle = ("# first root\n" + new String(Files.readAllBytes(new File(folder, "known.pem").toPath()),
                StandardCharsets.US_ASCII) + "\n# second root\n=====\n"
                + new String(Files.readAllBytes(new File(folder, "known2.pem").toPath()), StandardCharsets.US_ASCII)
                + "trailing text\n").getBytes(StandardCharsets.US_ASCII);
        final AtomicInteger opened = new AtomicInteger();
        Callable<InputStream> source = new Callable<InputStream>() {
            @Override public InputStream call() {
                opened.incrementAndGet();
                return new ByteArrayInputStream(bundle);
            }
        };
        Executor direct = new Executor() {
            @Override public void execute(Runnable task) { task.run(); }
        };
        VideoTrust trust = new VideoTrust(source, direct);
        check(trust.rootCount() == 0 && opened.get() == 0, "the bundle is not read before the first question");

        Server good = new Server("site"), unknownIssuer = new Server("stranger"), otherName = new Server("elsewhere");
        byte[] site = certificate("site"), twin = certificate("twin"), stranger = certificate("stranger");

        check(verify(trust, good.port(), site), "a chain to a bundled root is accepted");
        check(trust.rootCount() == 2, "both roots are read despite the text between them");
        check(verify(trust, good.port(), twin), "another certificate of the same issuer for the same name is accepted");
        check(!verify(trust, good.port(), stranger), "a certificate of an unknown issuer is refused on a good server");
        check(!verify(trust, good.port(), new byte[]{1, 2, 3}), "bytes that are not a certificate are refused");
        check(!verify(trust, unknownIssuer.port(), stranger), "a server with an unknown issuer is refused");
        check(unknownIssuer.handshakes.get() == 0, "and the handshake with it is not completed");
        check(!verify(trust, otherName.port(), certificate("elsewhere")), "a certificate for another name is refused");
        // The WebView reports an unknown issuer and nothing else, whatever else is wrong with the certificate.
        check(!verify(trust, good.port(), certificate("elsewhere")),
                "a certificate of a known issuer for another name is refused on a good server");
        check(!verify(trust, good.port(), certificate("expired")), "an expired certificate of a known issuer is refused");
        check(!verify(trust, good.port(), certificate("early")), "a certificate that is not valid yet is refused");

        // A server with a certificate per key type. The engine of the WebView is shown one of them, and an
        // older TLS client may be handed the other, whose intermediate authority is of no use for the first.
        chained("farm-ec", "EC", "known");
        chained("farm-rsa", "RSA", "known2");
        issue("farm-ec-twin", "EC", "farm-ec-ca", "known");
        chained("absent", "RSA", "known2");
        Server rsaFirst = new Server("rsa-first", both("farm-ec", "farm-rsa"), "_RSA_");
        Server ecFirst = new Server("ec-first", both("farm-ec", "farm-rsa"), "_ECDSA_");
        byte[] farmEc = certificate("farm-ec"), farmRsa = certificate("farm-rsa");
        int farmBefore = rsaFirst.handshakes.get();
        check(verify(trust, rsaFirst.port(), farmEc), "the ECDSA certificate of a server that prefers its RSA one is accepted");
        check(rsaFirst.handshakes.get() == farmBefore + 1, "and it takes one connection");
        check(verify(trust, rsaFirst.port(), farmRsa), "the RSA certificate of the same server is accepted");
        check(verify(trust, ecFirst.port(), farmRsa), "the RSA certificate of a server that prefers its ECDSA one is accepted");
        check(verify(trust, ecFirst.port(), farmEc), "the ECDSA certificate of the same server is accepted");
        check(verify(trust, rsaFirst.port(), certificate("farm-ec-twin")),
                "another certificate of the intermediate authority is accepted through the chain of its key type");
        check(!verify(trust, rsaFirst.port(), stranger), "a certificate of an unknown issuer is refused on such a server");
        check(!verify(trust, rsaFirst.port(), certificate("elsewhere")), "and so is a certificate for another name");
        int goodBefore = good.handshakes.get();
        check(!verify(trust, good.port(), certificate("absent")),
                "a certificate whose intermediate authority the server does not send is refused");
        check(good.handshakes.get() == goodBefore + 1,
                "after the server declined the key type of that certificate and was asked once more without it");

        String[] offered = {"TLS_AES_128_GCM_SHA256", "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256",
                "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256", "TLS_RSA_WITH_AES_128_CBC_SHA", "TLS_EMPTY_RENEGOTIATION_INFO_SCSV"};
        check(Arrays.equals(VideoTrust.suitesOf(offered, "ECDHE_ECDSA"),
                new String[]{"TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256", "TLS_EMPTY_RENEGOTIATION_INFO_SCSV"})
                && Arrays.equals(VideoTrust.suitesOf(offered, "ECDHE_RSA"), new String[]{"TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
                        "TLS_RSA_WITH_AES_128_CBC_SHA", "TLS_EMPTY_RENEGOTIATION_INFO_SCSV"}),
                "the suites of one key type are kept in their order, without those of TLS 1.3");
        check(VideoTrust.suitesOf(offered, "UNKNOWN") == null && VideoTrust.suitesOf(null, "ECDHE_RSA") == null
                && VideoTrust.suitesOf(new String[]{"TLS_AES_128_GCM_SHA256", "TLS_EMPTY_RENEGOTIATION_INFO_SCSV"}, "ECDHE_RSA") == null,
                "no limit for an unknown key type or a platform without such suites");

        X509Certificate named = (X509Certificate) store("site").getCertificate("leaf");
        X509Certificate wild = (X509Certificate) store("wild").getCertificate("leaf");
        X509Certificate other = (X509Certificate) store("elsewhere").getCertificate("leaf");
        check(VideoTrust.namesHost(named, "localhost") && VideoTrust.namesHost(named, "LOCALHOST")
                && VideoTrust.namesHost(named, "localhost."), "a name is compared without case and the final dot");
        check(VideoTrust.namesHost(named, "127.0.0.1") && !VideoTrust.namesHost(named, "127.0.0.2")
                && !VideoTrust.namesHost((X509Certificate) store("twin").getCertificate("leaf"), "127.0.0.1"),
                "an address is matched by an address entry only");
        check(!VideoTrust.namesHost(other, "localhost") && VideoTrust.namesHost(other, "other.example")
                && !VideoTrust.namesHost(other, "another.example") && !VideoTrust.namesHost(other, "example")
                && !VideoTrust.namesHost(other, "") && !VideoTrust.namesHost(other, null),
                "only the names in the certificate count");
        check(VideoTrust.namesHost(wild, "a.example.test") && VideoTrust.namesHost(wild, "plain.test")
                && !VideoTrust.namesHost(wild, "example.test") && !VideoTrust.namesHost(wild, "a.b.example.test")
                && !VideoTrust.namesHost(wild, "a.plain.test") && !VideoTrust.namesHost(wild, "aexample.test"),
                "a star stands for exactly one label");
        check(!VideoTrust.matchesDns("*.test", "a.test") && !VideoTrust.matchesDns("*", "localhost")
                && !VideoTrust.matchesDns("a*.example.test", "ab.example.test")
                && !VideoTrust.matchesDns("*.*.example.test", "a.b.example.test")
                && !VideoTrust.matchesDns("a.*.test", "a.b.test") && !VideoTrust.matchesDns("", "localhost")
                && VideoTrust.matchesDns("*.Example.Test.", "www.example.test"),
                "a star is accepted only as the whole first label of a longer name");
        long now = System.currentTimeMillis();
        check(VideoTrust.trustedUntil(now, named) == now + VideoTrust.TRUST_MEMORY_MS
                && VideoTrust.trustedUntil(named.getNotAfter().getTime() - 5000, named) == named.getNotAfter().getTime(),
                "a trusted answer is kept for half a day and never past the end of the certificate");
        check(opened.get() == 1, "the bundle is read once");

        // The asynchronous question used by the tab, with its memory of answers.
        String address = "https://localhost:" + good.port() + "/watch?v=1";
        int before = good.handshakes.get();
        check(Boolean.TRUE.equals(ask(trust, address, site)), "trusted through the question");
        int afterFirst = good.handshakes.get();
        check(afterFirst == before + 1, "one connection for the first question");
        check(Boolean.TRUE.equals(ask(trust, "https://localhost:" + good.port() + "/other", site)), "trusted again");
        check(good.handshakes.get() == afterFirst, "a trusted answer is remembered for the host");
        check(Boolean.FALSE.equals(ask(trust, address, stranger)), "refused through the question");
        int afterRefusal = good.handshakes.get();
        check(Boolean.FALSE.equals(ask(trust, address, stranger)), "refused again");
        check(good.handshakes.get() == afterRefusal, "a refusal is remembered for a while, not asked again at once");
        check(Boolean.FALSE.equals(ask(trust, "http://localhost:" + good.port() + "/", site)), "only https is judged");
        check(Boolean.FALSE.equals(ask(trust, address, null)), "no certificate, no trust");
        check(Boolean.FALSE.equals(ask(trust, "not an address", site)), "a malformed address is refused");
        check(Boolean.FALSE.equals(ask(trust, "https://localhost:" + unknownIssuer.port() + "/", stranger)),
                "an unknown issuer is refused through the question");

        VideoTrust empty = new VideoTrust(new Callable<InputStream>() {
            @Override public InputStream call() { return new ByteArrayInputStream("no certificates here\n".getBytes(StandardCharsets.US_ASCII)); }
        }, direct);
        check(Boolean.FALSE.equals(ask(empty, address, site)), "without roots nothing is trusted");
        empty.close();

        trust.close();
        good.socket.close();
        unknownIssuer.socket.close();
        otherName.socket.close();
        rsaFirst.socket.close();
        ecFirst.socket.close();
        File[] files = folder.listFiles();
        if (files != null) for (File file : files) file.delete();
        folder.delete();
        System.out.println("VideoTrustTest: " + checks + " assertions passed");
    }
}
