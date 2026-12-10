package hirs.attestationca.portal.configuration;

import lombok.extern.slf4j.Slf4j;

import org.apache.tomcat.util.net.SSLHostConfig;
import org.apache.tomcat.util.net.SSLHostConfigCertificate;
import org.apache.tomcat.util.net.SSLUtil;

import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.jsse.provider.BouncyCastleJsseProvider;

import org.bouncycastle.tls.SignatureScheme;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLServerSocketFactory;
import javax.net.ssl.SSLSessionContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509KeyManager;
import javax.net.ssl.X509TrustManager;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyManagementException;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.cert.X509Certificate;
import java.util.Locale;

/**
 * Configures the embedded Tomcat server to support ML-DSA TLS authentication
 * using the Bouncy Castle JSSE provider.
 *
 * <p>When an ML-DSA portal certificate is selected, this configuration loads
 * the existing HIRS keystore and truststore, converts the TLS credentials
 * to Bouncy Castle-compatible representations, and supplies Tomcat with
 * a custom TLS 1.3 context.
 *
 * <p>The default Tomcat TLS configuration is preserved when RSA or ECC
 * portal certificates are selected.
 */
@Slf4j
@Configuration
public class MldsaTomcatTlsConfig
        implements WebServerFactoryCustomizer<TomcatServletWebServerFactory> {

    private final Environment environment;

    /**
     * Constructs the ML-DSA Tomcat TLS configuration.
     *
     * @param environment the Spring environment containing the TLS properties
     */
    public MldsaTomcatTlsConfig(final Environment environment) {
        this.environment = environment;
    }

    /**
     * Customizes the embedded Tomcat server to use a Bouncy Castle TLS context
     * when an ML-DSA portal certificate is configured.
     *
     * @param factory the embedded Tomcat web server factory to customize
     */
    @Override
    public final void customize(final TomcatServletWebServerFactory factory) {

        String alias = environment.getProperty("server.ssl.key-alias", "");
        if (!alias.toLowerCase(Locale.ROOT).contains("mldsa")) {
            return;
        }
        Security.addProvider(new BouncyCastleProvider());
        Security.addProvider(new BouncyCastleJsseProvider("BC"));
        factory.addConnectorCustomizers(connector -> {
            try {
                org.apache.tomcat.util.net.SSLContext context = createMldsaContext(alias);
                int configured = 0;
                for (SSLHostConfig hostConfig : connector.getProtocolHandler().findSslHostConfigs()) {
                    hostConfig.setProtocols("TLSv1.3");
                    for (SSLHostConfigCertificate certificate : hostConfig.getCertificates()) {
                        certificate.setSslContext(context);
                        configured++;
                    }
                }
                if (configured == 0) {
                    throw new IllegalStateException("No Tomcat SSL certificates found");
                }
            } catch (Exception e) {
                throw new IllegalStateException("Failed to configure ML-DSA portal TLS", e);
            }
        });
    }

    /**
     * Creates a Bouncy Castle TLS context using the configured HIRS portal
     * credentials and truststore.
     *
     * @param alias the keystore alias of the ML-DSA portal private key
     * @return the initialized Tomcat-compatible TLS context
     * @throws Exception if the TLS credentials cannot be loaded, converted,
     *                   or used to initialize the TLS context
     */
    private org.apache.tomcat.util.net.SSLContext createMldsaContext(
            final String alias) throws Exception {
        String keyStorePath = environment.getRequiredProperty("server.ssl.key-store");
        char[] password = environment.getRequiredProperty(
                "server.ssl.key-store-password").toCharArray();
        char[] keyPassword = environment.getProperty("server.ssl.key-password",
                new String(password)).toCharArray();
        KeyStore sourceStore = KeyStore.getInstance("JKS");
        try (InputStream input = Files.newInputStream(Path.of(keyStorePath))) {
            sourceStore.load(input, password);
        }
        PrivateKey privateKey = (PrivateKey) sourceStore.getKey(alias, keyPassword);
        Certificate[] chain = sourceStore.getCertificateChain(alias);
        if (privateKey == null || chain == null || chain.length == 0) {
            throw new IllegalStateException(
                    "Missing TLS private key or certificate chain: " + alias);
        }

        // Convert the native Java ML-DSA key to BC format
        PrivateKey bcKey = KeyFactory.getInstance("ML-DSA", "BC")
                .generatePrivate(new PKCS8EncodedKeySpec(privateKey.getEncoded()));
        // Convert the certificates to BC representations
        CertificateFactory certificateFactory =
                CertificateFactory.getInstance("X.509", "BC");

        Certificate[] bcChain = new Certificate[chain.length];
        for (int i = 0; i < chain.length; i++) {
            bcChain[i] = certificateFactory.generateCertificate(
                    new ByteArrayInputStream(chain[i].getEncoded()));
        }

        // Create a keystore containing only the portal TLS credentials.
        KeyStore bcStore = KeyStore.getInstance("PKCS12", "BC");
        bcStore.load(null, null);
        bcStore.setKeyEntry(alias, bcKey, keyPassword, bcChain);
        KeyManagerFactory kmf = KeyManagerFactory.getInstance("PKIX", "BCJSSE");
        kmf.init(bcStore, keyPassword);

        KeyStore trustStore = KeyStore.getInstance("JKS");
        String trustStorePath = environment.getRequiredProperty("server.ssl.trust-store");
        char[] trustPassword = environment.getRequiredProperty(
                "server.ssl.trust-store-password").toCharArray();
        try (InputStream input = Files.newInputStream(Path.of(trustStorePath))) {
            trustStore.load(input, trustPassword);
        }
        TrustManagerFactory tmf = TrustManagerFactory.getInstance("PKIX", "BCJSSE");
        tmf.init(trustStore);

        X509KeyManager keyManager = null;
        X509TrustManager trustManager = null;
        for (KeyManager manager : kmf.getKeyManagers()) {
            if (manager instanceof X509KeyManager x509Manager) {
                keyManager = x509Manager;
                break;
            }
        }
        for (TrustManager manager : tmf.getTrustManagers()) {
            if (manager instanceof X509TrustManager x509Manager) {
                trustManager = x509Manager;
                break;
            }
        }
        if (keyManager == null || trustManager == null) {
            throw new IllegalStateException(
                    "Unable to initialize BCJSSE TLS managers");
        }

        SSLContext context = SSLContext.getInstance("TLSv1.3", "BCJSSE");
        context.init(new KeyManager[]{keyManager}, new TrustManager[]{trustManager}, null);
        return new MldsaSslContext(SSLUtil.createSSLContext(context, keyManager, trustManager));
    }

    /**
     * Wraps a Tomcat TLS context to enable ML-DSA signature schemes
     * without modifying JVM-wide system properties.
     */
    private static final class MldsaSslContext implements org.apache.tomcat.util.net.SSLContext {

        private final org.apache.tomcat.util.net.SSLContext delegate;

        private MldsaSslContext(
                final org.apache.tomcat.util.net.SSLContext delegate) {
            this.delegate = delegate;
        }

        @Override
        public SSLEngine createSSLEngine() {
            SSLEngine engine = delegate.createSSLEngine();
            if (System.getProperty("jdk.tls.server.SignatureSchemes") == null) {
                SSLParameters parameters = engine.getSSLParameters();
                parameters.setSignatureSchemes(new String[]{
                        SignatureScheme.getName(SignatureScheme.mldsa65),
                        SignatureScheme.getName(SignatureScheme.mldsa44),
                        SignatureScheme.getName(SignatureScheme.mldsa87)
                });
                engine.setSSLParameters(parameters);
            }
            return engine;
        }

        @Override
        public void init(final KeyManager[] kms,
                         final TrustManager[] tms,
                         final SecureRandom sr) throws KeyManagementException {
            delegate.init(kms, tms, sr);
        }

        @Override
        public void destroy() {
            delegate.destroy();
        }

        @Override
        public SSLSessionContext getServerSessionContext() {
            return delegate.getServerSessionContext();
        }

        @Override
        public SSLServerSocketFactory getServerSocketFactory() {
            return delegate.getServerSocketFactory();
        }

        @Override
        public SSLParameters getSupportedSSLParameters() {
            return delegate.getSupportedSSLParameters();
        }

        @Override
        public X509Certificate[] getCertificateChain(final String alias) {
            return delegate.getCertificateChain(alias);
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return delegate.getAcceptedIssuers();
        }
    }
}
