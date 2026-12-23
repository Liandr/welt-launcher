package com.welt.launcher;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.HashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * Second opinion on a certificate that the head unit's own trust store rejects.
 *
 * The store of the CQ1301 dates from 2016. It has no root of Let's Encrypt (rutube.ru) and none of the
 * current HARICA roots (vkvideo.ru), so the WebView reports such sites as untrusted. A certificate is
 * accepted here only when its chain leads to a root of the current Mozilla list shipped in the APK,
 * it is within its dates and it names the host. The WebView reports only the gravest problem of a
 * certificate, so an unknown issuer may hide a wrong name or an expired date: both are checked here
 * again. Plain Java, no Android classes.
 */
class VideoTrust {
    interface Verdict { void result(boolean trusted, String reason); }

    private static final String BEGIN = "-----BEGIN CERTIFICATE-----", END = "-----END CERTIFICATE-----";
    private static final int TIMEOUT_MS = 8000;
    private static final long REFUSAL_MEMORY_MS = 30000;
    /** A trusted answer is asked again after this long, and never outlives the certificate. */
    static final long TRUST_MEMORY_MS = 12 * 60 * 60 * 1000L;

    private final Callable<InputStream> bundle;
    private final Executor caller;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "WeltVideoTrust");
            thread.setDaemon(true);
            return thread;
        }
    });
    /** Until when an answer by host, port and certificate holds; touched on the caller's thread only. */
    private final HashMap<String, Long> trusted = new HashMap<String, Long>(), refused = new HashMap<String, Long>();
    /** Loaded on the worker thread at the first question. */
    private X509TrustManager roots;
    private int rootCount;

    /**
     * @param bundle opens the PEM file with the roots
     * @param caller runs the verdicts, on the thread that asks the questions
     */
    VideoTrust(Callable<InputStream> bundle, Executor caller) {
        this.bundle = bundle;
        this.caller = caller;
    }

    /** Number of roots read from the bundle; zero before the first question. */
    int rootCount() { return rootCount; }

    /**
     * Asks whether the certificate served for an https address leads to a current root.
     * The verdict arrives through the caller's executor; a refusal is remembered for half a minute.
     */
    void check(String address, final byte[] leaf, final Verdict verdict) {
        final String host;
        final int port;
        try {
            URL url = new URL(address);
            if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getHost().isEmpty() || leaf == null) {
                verdict.result(false, "not an https address");
                return;
            }
            host = url.getHost();
            port = url.getPort() < 0 ? 443 : url.getPort();
        } catch (Exception malformed) {
            verdict.result(false, "malformed address");
            return;
        }
        final String key = host + ':' + port + ':' + fingerprint(leaf);
        long now = System.currentTimeMillis();
        Long until = trusted.get(key);
        if (until != null && now < until) {
            verdict.result(true, null);
            return;
        }
        until = refused.get(key);
        if (until != null && now < until) {
            verdict.result(false, "refused a moment ago");
            return;
        }
        worker.execute(new Runnable() {
            @Override public void run() {
                boolean accepted = false;
                String reason = null;
                long holds = 0;
                try {
                    accepted = verify(host, port, leaf);
                    if (accepted) holds = trustedUntil(System.currentTimeMillis(), parse(leaf));
                    else reason = "the chain does not match";
                } catch (Exception failed) {
                    accepted = false;
                    reason = failed.getClass().getSimpleName() + ": " + failed.getMessage();
                }
                final boolean answer = accepted;
                final String why = reason;
                final long memory = holds;
                caller.execute(new Runnable() {
                    @Override public void run() {
                        if (answer) {
                            refused.remove(key);
                            trusted.put(key, memory);
                        } else {
                            trusted.remove(key);
                            refused.put(key, System.currentTimeMillis() + REFUSAL_MEMORY_MS);
                        }
                        verdict.result(answer, why);
                    }
                });
            }
        });
    }

    /** A trusted answer holds for half a day at most and ends with the certificate. */
    static long trustedUntil(long now, X509Certificate leaf) {
        return Math.min(now + TRUST_MEMORY_MS, leaf.getNotAfter().getTime());
    }

    private static X509Certificate parse(byte[] encoded) throws CertificateException {
        return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(encoded));
    }

    void close() { worker.shutdownNow(); }

    /**
     * Connects to the server with the bundled roots as the only trust anchors. The connection checks
     * the chain, the dates and the host name of the certificate served here. The certificate shown to
     * the WebView is accepted when it is that very certificate, or when it names the host itself, is
     * within its dates and chains to a bundled root through the intermediates served here.
     *
     * A server may keep one certificate per key type, each under an intermediate authority of its own,
     * and choose by what the client offers: the engine of the WebView is shown the ECDSA one where
     * the TLS of an old platform is handed the RSA one. So the server is asked first with the cipher
     * suites of the key type in question only, and without that limit when it declines.
     */
    boolean verify(String host, int port, byte[] leaf) throws Exception {
        X509TrustManager anchors = roots();
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(null, new TrustManager[]{anchors}, null);
        SSLSocketFactory sockets = tls.getSocketFactory();
        String[] suites = suitesOf(sockets.getDefaultCipherSuites(), keyExchange(leaf));
        Certificate[] served = null;
        if (suites != null) {
            try {
                served = served(new Narrowed(sockets, suites), host, port);
            } catch (SSLException declined) {
                // No certificate of this key type for this client, or one that does not pass.
            }
        }
        if (served == null) served = served(sockets, host, port);
        if (served == null || served.length == 0) return false;
        if (Arrays.equals(served[0].getEncoded(), leaf)) return true;
        // A server farm may hand out several valid certificates for one name. Nothing but this
        // code has compared the other certificate with the host, so the name is checked first.
        X509Certificate[] chain = new X509Certificate[served.length];
        chain[0] = parse(leaf);
        if (!namesHost(chain[0], host)) return false;
        chain[0].checkValidity();
        for (int i = 1; i < served.length; i++) chain[i] = (X509Certificate) served[i];
        anchors.checkServerTrusted(chain, keyExchange(chain[0]));
        return true;
    }

    /** The chain of a connection that passed the checks of the trust manager behind the sockets. */
    private static Certificate[] served(SSLSocketFactory sockets, String host, int port) throws Exception {
        HttpsURLConnection link = (HttpsURLConnection) new URL("https", host, port, "/").openConnection();
        try {
            link.setSSLSocketFactory(sockets);
            link.setConnectTimeout(TIMEOUT_MS);
            link.setReadTimeout(TIMEOUT_MS);
            link.setInstanceFollowRedirects(false);
            link.setUseCaches(false);
            link.setRequestMethod("HEAD");
            link.connect();
            return servedChain(link);
        } finally {
            link.disconnect();
        }
    }

    /**
     * The cipher suites that make a server answer with a certificate of one key type: those of the
     * given key exchange, "ECDHE_ECDSA" or "ECDHE_RSA". Null when the key type is unknown or the
     * platform has no such suite. The suites of TLS 1.3 name no key type and are left out.
     */
    static String[] suitesOf(String[] enabled, String keyExchange) {
        String mark = "ECDHE_ECDSA".equals(keyExchange) ? "_ECDSA_" : "ECDHE_RSA".equals(keyExchange) ? "_RSA_" : null;
        if (mark == null || enabled == null) return null;
        ArrayList<String> kept = new ArrayList<String>();
        for (String suite : enabled) if (suite.contains(mark)) kept.add(suite);
        if (kept.isEmpty()) return null;
        // Not a cipher suite but a signal for the server, which this platform lists among them.
        for (String suite : enabled) if ("TLS_EMPTY_RENEGOTIATION_INFO_SCSV".equals(suite)) kept.add(suite);
        return kept.toArray(new String[0]);
    }

    /** Sockets of another factory that offer the given cipher suites only. */
    private static final class Narrowed extends SSLSocketFactory {
        private final SSLSocketFactory all;
        private final String[] suites;

        Narrowed(SSLSocketFactory all, String[] suites) {
            this.all = all;
            this.suites = suites;
        }

        private Socket narrow(Socket socket) {
            if (socket instanceof SSLSocket) ((SSLSocket) socket).setEnabledCipherSuites(suites);
            return socket;
        }

        @Override public String[] getDefaultCipherSuites() { return suites.clone(); }
        @Override public String[] getSupportedCipherSuites() { return suites.clone(); }
        @Override public Socket createSocket() throws IOException { return narrow(all.createSocket()); }
        @Override public Socket createSocket(Socket socket, String host, int port, boolean autoClose) throws IOException {
            return narrow(all.createSocket(socket, host, port, autoClose));
        }
        @Override public Socket createSocket(String host, int port) throws IOException {
            return narrow(all.createSocket(host, port));
        }
        @Override public Socket createSocket(String host, int port, InetAddress local, int localPort) throws IOException {
            return narrow(all.createSocket(host, port, local, localPort));
        }
        @Override public Socket createSocket(InetAddress host, int port) throws IOException {
            return narrow(all.createSocket(host, port));
        }
        @Override public Socket createSocket(InetAddress host, int port, InetAddress local, int localPort) throws IOException {
            return narrow(all.createSocket(host, port, local, localPort));
        }
    }

    /**
     * Whether the certificate is issued for the host: by a DNS name among its alternative names, where
     * a leading "*" stands for exactly one label, or by an address when the host is an address.
     * The common name is not consulted, as in every current browser.
     */
    static boolean namesHost(X509Certificate certificate, String host) {
        if (host == null) return false;
        String wanted = host.toLowerCase(Locale.ROOT);
        if (wanted.startsWith("[") && wanted.endsWith("]")) wanted = wanted.substring(1, wanted.length() - 1);
        if (wanted.endsWith(".")) wanted = wanted.substring(0, wanted.length() - 1);
        if (wanted.isEmpty()) return false;
        boolean address = wanted.indexOf(':') >= 0 || wanted.matches("[0-9.]+");
        Collection<List<?>> names;
        try {
            names = certificate.getSubjectAlternativeNames();
        } catch (CertificateException unreadable) {
            return false;
        }
        if (names == null) return false;
        for (List<?> entry : names) {
            if (entry == null || entry.size() < 2 || !(entry.get(0) instanceof Integer) || !(entry.get(1) instanceof String)) {
                continue;
            }
            int kind = (Integer) entry.get(0);
            String name = (String) entry.get(1);
            if (address ? kind == 7 && sameAddress(name, wanted) : kind == 2 && matchesDns(name, wanted)) return true;
        }
        return false;
    }

    /** @param host lower case, without a trailing dot */
    static boolean matchesDns(String pattern, String host) {
        if (pattern == null || host == null || host.isEmpty()) return false;
        String name = pattern.toLowerCase(Locale.ROOT);
        if (name.endsWith(".")) name = name.substring(0, name.length() - 1);
        if (name.isEmpty()) return false;
        if (name.indexOf('*') < 0) return name.equals(host);
        // Only "*.two.labels" or longer: the star is the whole first label and stands for one label.
        if (!name.startsWith("*.") || name.indexOf('*', 1) >= 0) return false;
        String rest = name.substring(1);
        if (rest.indexOf('.', 1) < 0 || !host.endsWith(rest)) return false;
        String label = host.substring(0, host.length() - rest.length());
        return !label.isEmpty() && label.indexOf('.') < 0;
    }

    /** Both are numeric addresses here, so nothing is looked up. */
    private static boolean sameAddress(String one, String other) {
        if (!one.matches("[0-9a-fA-F:.]+") || !other.matches("[0-9a-fA-F:.]+")) return false;
        try {
            return InetAddress.getByName(one).equals(InetAddress.getByName(other));
        } catch (Exception malformed) {
            return false;
        }
    }

    /** Trust managers want the name of a key exchange, not of a key. */
    private static String keyExchange(X509Certificate certificate) {
        String key = certificate.getPublicKey().getAlgorithm();
        return "RSA".equalsIgnoreCase(key) ? "ECDHE_RSA" : key.toUpperCase().startsWith("EC") ? "ECDHE_ECDSA" : "UNKNOWN";
    }

    /** The key exchange of an encoded certificate; "UNKNOWN" when it cannot be read. */
    private static String keyExchange(byte[] encoded) {
        try {
            return keyExchange(parse(encoded));
        } catch (Exception unreadable) {
            return "UNKNOWN";
        }
    }

    private static Certificate[] servedChain(HttpsURLConnection link) throws Exception {
        try {
            Certificate[] chain = link.getServerCertificates();
            if (chain != null) return chain;
        } catch (IllegalStateException notConnectedYet) {
            // Some implementations finish the handshake only with the first request.
        }
        link.getResponseCode();
        return link.getServerCertificates();
    }

    private synchronized X509TrustManager roots() throws Exception {
        if (roots != null) return roots;
        KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null, null);
        CertificateFactory x509 = CertificateFactory.getInstance("X.509");
        String text;
        InputStream in = bundle.call();
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            for (int n; (n = in.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
            text = new String(bytes.toByteArray(), StandardCharsets.US_ASCII);
        } finally {
            in.close();
        }
        // The platform parser stops at text between two certificates, so every block is read on its own.
        int count = 0;
        for (int from = text.indexOf(BEGIN); from >= 0; from = text.indexOf(BEGIN, from + 1)) {
            int to = text.indexOf(END, from);
            if (to < 0) break;
            byte[] block = (text.substring(from, to + END.length()) + "\n").getBytes(StandardCharsets.US_ASCII);
            try {
                store.setCertificateEntry("root" + count, x509.generateCertificate(new ByteArrayInputStream(block)));
                count++;
            } catch (CertificateException unreadable) {
                // A root this platform cannot read is left out; the others still serve.
            }
        }
        if (count == 0) throw new IllegalStateException("no roots in the bundle");
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(store);
        for (TrustManager manager : factory.getTrustManagers()) {
            if (manager instanceof X509TrustManager) {
                rootCount = count;
                roots = (X509TrustManager) manager;
                return roots;
            }
        }
        throw new IllegalStateException("no X.509 trust manager");
    }

    private static String fingerprint(byte[] certificate) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(certificate);
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < 12; i++) text.append(String.format("%02x", digest[i]));
            return text.toString();
        } catch (Exception unavailable) {
            return Integer.toHexString(Arrays.hashCode(certificate));
        }
    }
}
