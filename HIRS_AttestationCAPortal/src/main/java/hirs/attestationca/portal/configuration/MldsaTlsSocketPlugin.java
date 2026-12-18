package hirs.attestationca.portal.configuration;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.sql.SQLException;

import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;

import org.bouncycastle.tls.SignatureScheme;
import org.mariadb.jdbc.Configuration;
import org.mariadb.jdbc.HostAddress;
import org.mariadb.jdbc.export.ExceptionFactory;
import org.mariadb.jdbc.export.SslMode;
import org.mariadb.jdbc.plugin.tls.main.DefaultTlsSocketPlugin;

/**
 * MariaDB TLS plugin supporting ML-DSA certificates
 * through Bouncy Castle JSSE.
 */
public class MldsaTlsSocketPlugin extends DefaultTlsSocketPlugin {

    private KeyManager[] keyManagers;
    private TrustManager[] trustManagers;

    /**
     * Returns the identifier used by MariaDB to select this TLS plugin.
     *
     * @return the ML-DSA plugin identifier
     */
    @Override
    public String type() {
        return "MLDSA";
    }

    /**
     * Initializes BCJSSE key managers using the ML-DSA client credentials
     * loaded from a PKCS12 keystore.
     *
     * @param conf the database connection configuration
     * @param exceptionFactory the MariaDB exception factory
     * @return the initialized key managers
     * @throws SQLException if key manager initialization fails
     */
    @Override
    public KeyManager[] getKeyManager(final Configuration conf,
                                      final ExceptionFactory exceptionFactory)
            throws SQLException {
        try {
            char[] password = conf.keyStorePassword().toCharArray();
            char[] keyPassword = conf.keyPassword() != null
                    ? conf.keyPassword().toCharArray()
                    : password;
            KeyStore keyStore = KeyStore.getInstance("PKCS12", "BC");
            try (InputStream input = new FileInputStream(conf.keyStore())) {
                keyStore.load(input, password);
            }
            KeyManagerFactory kmf = KeyManagerFactory.getInstance("PKIX", "BCJSSE");
            kmf.init(keyStore, keyPassword);
            keyManagers = kmf.getKeyManagers();
            return keyManagers;
        } catch (IOException | GeneralSecurityException e) {
            throw new SQLException("Failed to initialize ML-DSA key manager", "08000", e);
        }
    }

    /**
     * Initializes BCJSSE trust managers using the configured CA certificates
     * to authenticate the database server.
     *
     * @param conf the database connection configuration
     * @param exceptionFactory the MariaDB exception factory
     * @param hostAddress the database server address and SSL configuration
     * @return the initialized trust managers
     * @throws SQLException if the SSL mode is unsupported or initialization fails
     */
    @Override
    public TrustManager[] getTrustManager(final Configuration conf,
                                          final ExceptionFactory exceptionFactory,
                                          final HostAddress hostAddress) throws SQLException {
        SslMode sslMode = hostAddress.sslMode == null ? conf.sslMode() : hostAddress.sslMode;
        if (sslMode != SslMode.VERIFY_CA && sslMode != SslMode.VERIFY_FULL) {
            throw new SQLException("ML-DSA requires VERIFY_CA or VERIFY_FULL", "08000");
        }
        try {
            KeyStore trustStore = KeyStore.getInstance("PKCS12", "BC");
            trustStore.load(null, null);
            CertificateFactory cf = CertificateFactory.getInstance("X.509", "BC");
            try (InputStream input = new FileInputStream(conf.serverSslCert())) {
                int i = 0;
                for (Certificate cert : cf.generateCertificates(input)) {
                    trustStore.setCertificateEntry("ca-" + i++, cert);
                }
            }
            TrustManagerFactory tmf = TrustManagerFactory.getInstance("PKIX", "BCJSSE");
            tmf.init(trustStore);
            trustManagers = tmf.getTrustManagers();
            return trustManagers;
        } catch (IOException | GeneralSecurityException e) {
            throw new SQLException("Failed to initialize ML-DSA trust manager", "08000", e);
        }
    }

    /**
     * Creates a BCJSSE TLS 1.3 socket using the initialized key and trust managers.
     * Enable ML-DSA signature schemes for this TLS connection only when no explicit
     * JVM configuration is provided
     *
     * @param socket the underlying network socket
     * @param sslSocketFactory the default socket factory, unused by this plugin
     * @return the TLS-enabled socket
     * @throws IOException if socket creation or TLS initialization fails
     */
    @Override
    public SSLSocket createSocket(final Socket socket, final SSLSocketFactory sslSocketFactory)
            throws IOException {
        try {
            SSLContext context = SSLContext.getInstance("TLSv1.3", "BCJSSE");
            context.init(keyManagers, trustManagers, null);
            SSLSocket sslSocket = super.createSocket(socket, context.getSocketFactory());
            if (System.getProperty("jdk.tls.client.SignatureSchemes") == null) {
                SSLParameters parameters = sslSocket.getSSLParameters();
                parameters.setSignatureSchemes(new String[]{
                        SignatureScheme.getName(SignatureScheme.mldsa65),
                        SignatureScheme.getName(SignatureScheme.mldsa44),
                        SignatureScheme.getName(SignatureScheme.mldsa87)
                });
                sslSocket.setSSLParameters(parameters);
            }
            return sslSocket;
        } catch (GeneralSecurityException e) {
            throw new IOException("Failed to initialize ML-DSA TLS socket", e);
        }
    }
}
