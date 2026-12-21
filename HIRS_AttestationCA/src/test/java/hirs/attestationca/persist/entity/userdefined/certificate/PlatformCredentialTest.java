package hirs.attestationca.persist.entity.userdefined.certificate;

import hirs.attestationca.persist.entity.userdefined.AbstractUserdefinedEntityTest;
import hirs.attestationca.persist.entity.userdefined.Certificate;
import hirs.attestationca.persist.dto.PlatformCertificateDetails;
import hirs.attestationca.persist.service.PlatformComponentResults;
import hirs.utils.enums.DeviceInfoEnums;
import org.bouncycastle.util.encoders.Base64;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import paccor.diagnostics.CertificateDiagnostics;
import paccor.validator.SpecificationValidationReport;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Tests that a PlatformCredential parses its fields correctly.
 */
public class PlatformCredentialTest extends AbstractUserdefinedEntityTest {

    /**
     * Platform Certificate 2.0 with all the expected data.
     */
    static final String TEST_PLATFORM_CERT2_1 =
            "/validation/platform_credentials_2/basic_plat_cert.pem";

    /**
     * Platform Certificate 1.1 with platform properties, re-encoded from large_attribute_spec2.txt with a
     * fixed TCG credential specification attribute.
     */
    static final String TEST_PLATFORM_CERT2_SPEC2 =
            "/validation/platform_credentials_2/large_attribute_spec2_reencoded.der";

    /**
     * Invalid Platform Certificate 1.1 where the TCG credential specification attribute wraps its value in an extra
     * SEQUENCE.
     */
    static final String TEST_PLATFORM_CERT2_SPEC2_WRAPPED_SPECIFICATION =
            "/validation/platform_credentials_2/large_attribute_spec2.txt";

    /**
     * Platform Certificate 2.0 with all the expected data.
     */
    static final String TEST_PLATFORM_CERT2_2 =
            "/validation/platform_credentials_2/small_plat_cert.pem";

    /**
     * Platform Certificate 2.0 with all the expected data.
     */
    static final String TEST_PLATFORM_CERT2_3 =
            "/validation/platform_credentials_2/medium_plat_cert.pem";

    /**
     * words.
     */
    static final String TEST_BASE_PLATFORM_CERT_1 =
            "/validation/platform_credentials/plat_base_cert1.pem";

    /**
     * words.
     */
    static final String TEST_DELTA_PLATFORM_CERT_1 =
            "/validation/platform_credentials/plat_delta_cert1.pem";

    /**
     * Platform Certificate 2.0 with all the expected data.
     */
    static final String TEST_PLATFORM_CERT2_4 =
            "/validation/platform_credentials_2/large_plat_cert.pem";

    /**
     * PEM file containing a platform certificate followed by its issuing CA certificate.
     */
    static final String TEST_PLATFORM_CERT_WITH_CA_BUNDLE =
            "/validation/platform_credentials_2/plat_cert_with_ca_cert_bundle.pem";

    /**
     * PEM file containing a CA certificate followed by a platform certificate.
     */
    static final String TEST_CA_WITH_PLATFORM_CERT_BUNDLE =
            "/validation/platform_credentials_2/ca_cert_with_plat_cert_bundle.pem";

    private static final String EXPECTED_CERT_SIGNATURE_FOR_CERTS_1 =
            "425F6B2203EC6C651F3DA38416A39DB9B4D954A45FB1D1396D079ABE7"
                    + "29E6299297CFB57A971559BB29E13E1AABBF5E99C11968FED7B53CE3F"
                    + "4C71A889E893168A90C05F0F0D936B8D7E87531C616749DB647684DD2"
                    + "E430B6FB3B62F286407E99B7EC2D20860528C4E4DB3C7617BC321DF1E"
                    + "0E5F8DF601CB257BDE941E43CB0A8ED2B9EF1E95872C3FAE5A7195E16"
                    + "9D14C05BD6051BA1AEED482E5322CA58D09CD9979EF8C166198C83BA7"
                    + "243A2C79B9346B92ABB8C14E3AE950D5EB2E23CBEF1F124981949A413"
                    + "7EBE52DB0F4C1E8DD515E9FF0A22CE852FA85C7648D160F39F391E868"
                    + "74660B7FAA9ED150A36F0210B28AB6F840FCC61D81CD4F6FFF11B2A8";




    private static final String EXPECTED_CERT_SIGNATURE_FOR_CERT2_1 =
            "MIIDZTCCAk2gAwIBAgIBATANBgkqhkiG9w0BAQUFADBUMQswCQYDVQQGEwJVUzEUMBI"
                    + "GA1UECgwLRXhhbXBsZS5vcmcxDTALBgNVBAsMBHRlc3QxIDAeBgNVBAMMF1BsYXRmb"
                    + "3JtIENlcnRpZmljYXRlIENBMB4XDTE4MDQwNDE2NDUyMloXDTI4MDQwMzE2NDUyMlow"
                    + "VDELMAkGA1UEBhMCVVMxFDASBgNVBAoMC0V4YW1wbGUub3JnMQ0wCwYDVQQLDAR0Z"
                    + "XN0MSAwHgYDVQQDDBdQbGF0Zm9ybSBDZXJ0aWZpY2F0ZSBDQTCCASIwDQYJKoZIhv"
                    + "cNAQEBBQADggEPADCCAQoCggEBAKYnSJ7gHWl9BytxJQWWaYQzuYWjoeQ8PnLkYMm"
                    + "Kk8bV1v6hqRAg76p0QERubwtvDc3Rw0pVl5SqLku4ZzX7fzf3ra8IcrjR112f/ecAa"
                    + "gf+f4855anoYvBC5hELHnh6PQSyjl7wJJZiVLsB61gsumqfos5DnlaxoriUfW8Th26"
                    + "psnNIB+sbsn1f9WOHTDgXy81SGbgpG5+6joz1wXqpJvzZihIUNUSy8XQeusS22ZymI"
                    + "abL/Gs1P4doiJMeF651MNwjB/vdyG46KT56pDzc6TKJqo80Gb6HaeDS5RcakA9dRHz"
                    + "Vq7a3DOtzeNx84Cwl51tfE5MB/9mVP8grPjS5mQ8CAwEAAaNCMEAwDgYDVR0PAQH/B"
                    + "AQDAgIEMA8GA1UdEwEB/wQFMAMBAf8wHQYDVR0OBBYEFNszjDaflH5+feDx2e/3OHI"
                    + "Fx/XrMA0GCSqGSIb3DQEBBQUAA4IBAQBkAGcfS3yLGQ4s/UXJjpyr8yGPJSvpbP87d"
                    + "B+9dtncXhaHikOAXDXh+4uwhbU1vxWoatetJR0SYj+hFfPeyhqOz8NXP0L4IZFQOe7"
                    + "23VNyTIhjpcbV/aqQq6wUC8FAvfsUc9FGZFjyKrWv/r454Wt3YSca6nlSOSWAU3xmW"
                    + "32E3upuduJT4+a/VTvx2/4tPqPxe9fgQU+RkuZwWTL/1l0G/IbpnEVWB+BmY3VdNAy"
                    + "au2zASSlprrEHQ4yr2u4QoOxbOmFx9aQIBHGw2srb4/iWegwfLxFLRnvqSTQp2ZU8i"
                    + "AD2mtNMSHSGu26zfmjtu2EokCrFCa2cSbOZV9pTkQQ4";

    /**
     * Tests that a platform credential whose subject alternative name is not a GeneralNames sequence is rejected.
     *
     * @throws URISyntaxException if there is a problem constructing the cert's URI
     */
    @Test
    public final void rejectsPlatformCertificateWithMalformedSubjectAlternativeName() throws URISyntaxException {
        URL resource = this.getClass().getResource(TEST_PLATFORM_CERT_1);
        Path certPath = Paths.get(resource.toURI());

        try {
            new PlatformCredential(certPath);
            //fail if it manages to parse the certificate
            fail("Invalid certificate was parsed.");
        } catch (IOException ex) {
            if (ex == null || ex.getMessage().isEmpty()) {
                //fail if the exception is empty or null
                fail("Invalid Certificate produce null or empty exception");
            } else {
                Assertions.assertEquals(ex.getMessage(), "Invalid Attribute Credential Type: ");
            }
        }
    }

    /**
     * Tests that paccor reports a TCG credential specification attribute wrapped in an extra SEQUENCE as present.
     *
     * @throws IOException        if an IO error occurs during processing
     * @throws URISyntaxException if there is a problem constructing the cert's URI
     */
    @Test
    public final void wrappedCredentialSpecificationIsReportedAsUndecodable() throws IOException, URISyntaxException {
        for (String wrapped : List.of(TEST_PLATFORM_CERT_6_WRAPPED_SPECIFICATION,
                TEST_PLATFORM_CERT2_SPEC2_WRAPPED_SPECIFICATION)) {
            SpecificationValidationReport report = specificationReport(wrapped);
            Assertions.assertFalse(report.ok(), wrapped);
            Assertions.assertTrue(report.issues().stream().anyMatch(issue -> issue.contains(
                            "TCG credential specification attribute that could not be decoded")),
                    wrapped + ": " + report.issues());
        }
        for (String reencoded : List.of(TEST_PLATFORM_CERT_6, TEST_PLATFORM_CERT2_SPEC2)) {
            SpecificationValidationReport report = specificationReport(reencoded);
            Assertions.assertTrue(report.ok(), reencoded + ": " + report.issues());
        }
    }

    /**
     * Runs paccor's specification check on a test resource to get diagnostics.
     *
     * @param resource test resource path
     * @return paccor's specification report
     * @throws IOException        if the resource cannot be read
     * @throws URISyntaxException if there is a problem constructing the resource's URI
     */
    private SpecificationValidationReport specificationReport(final String resource)
            throws IOException, URISyntaxException {
        byte[] bytes = Files.readAllBytes(Paths.get(this.getClass().getResource(resource).toURI()));
        return CertificateDiagnostics.inspect(bytes).specification().orElseThrow();
    }

    /**
     * Tests isIssuer of a platform credential.
     *
     * @throws IOException        if an IO error occurs during processing
     * @throws URISyntaxException if there is a problem constructing the cert's URI
     */
    @Test
    public final void testIsIssuer() throws IOException, URISyntaxException {

        URL resource = this.getClass().getResource(TEST_PLATFORM_CERT2_1);
        Path certPath = Paths.get(resource.toURI());

        PlatformCredential platformCert = new PlatformCredential(certPath);

        Certificate issuer = new CertificateAuthorityCredential(
                Base64.decode(EXPECTED_CERT_SIGNATURE_FOR_CERT2_1));

        //Check if issuer certificate issued the platform credential
        Assertions.assertTrue(platformCert.isIssuer(issuer).isEmpty());
    }

    /**
     * Tests the components, platform properties and platform properties URI of a version 1 platform configuration,
     * as paccor reads them.
     *
     * @throws IOException        if an IO error occurs during processing
     * @throws URISyntaxException if there is a problem constructing the cert's URI
     */
    @Test
    public final void testPlatformConfiguration() throws IOException, URISyntaxException {
        PlatformCredential platformCert = credential(TEST_PLATFORM_CERT2_1);
        List<ComponentResult> components = PlatformComponentResults.build(platformCert);
        final int expectedComponentsSize = 7;
        Assertions.assertEquals(expectedComponentsSize, components.size());

        ComponentResult component = components.get(1);
        Assertions.assertEquals("Intel Corporation", component.getManufacturer());
        Assertions.assertEquals("NUC7i5DNB", component.getModel());
        Assertions.assertEquals("BTDN732000QM", component.getSerialNumber());

        component = components.get(2);
        Assertions.assertEquals("Intel(R) Corporation", component.getManufacturer());
        Assertions.assertEquals("Core i5", component.getModel());
        Assertions.assertTrue(component.isFieldReplaceable());

        final int component5Position = 4;
        component = components.get(component5Position);
        Assertions.assertEquals("Ethernet Connection I219-LM", component.getModel());
        Assertions.assertEquals("8c:0f:6f:72:c6:c5", component.getComponentAddresses().get(0).getAddressValueString());
        Assertions.assertEquals("ethernet mac", component.getComponentAddresses().get(0).getAddressTypeString());

        PlatformCertificateDetails details = PlatformCertificateDetails.of(platformCert, List.of());
        Assertions.assertEquals(List.of(new PlatformCertificateDetails.PropertyRow("vPro", "true", null),
                new PlatformCertificateDetails.PropertyRow("AMT", "true", null)), details.platformProperties());
        Assertions.assertEquals(new PlatformCertificateDetails.UriRow(
                "https://www.intel.com/platformproperties.xml", null, null), details.platformPropertiesUri());
    }

    /**
     * Tests a v1 platform configuration with platform properties and no components.
     *
     * @throws IOException        if an IO error occurs during processing
     * @throws URISyntaxException if there is a problem constructing the cert's URI
     */
    @Test
    public final void testPlatformConfiguration2() throws IOException, URISyntaxException {
        PlatformCredential platformCert = credential(TEST_PLATFORM_CERT2_2);
        Assertions.assertTrue(PlatformComponentResults.build(platformCert).isEmpty());
        Assertions.assertEquals(List.of(new PlatformCertificateDetails.PropertyRow("vPro", "true", null),
                        new PlatformCertificateDetails.PropertyRow("AMT", "true", null)),
                PlatformCertificateDetails.of(platformCert, List.of()).platformProperties());
    }

    /**
     * Tests a v1 platform configuration's components and properties, and the TBB security assertions.
     *
     * @throws IOException        if an IO error occurs during processing
     * @throws URISyntaxException if there is a problem constructing the cert's URI
     */
    @Test
    public final void testPlatformConfiguration3() throws IOException, URISyntaxException {
        PlatformCredential platformCert = credential(TEST_PLATFORM_CERT2_3);
        List<ComponentResult> components = PlatformComponentResults.build(platformCert);
        final int expectedComponentsSize = 3;
        Assertions.assertEquals(expectedComponentsSize, components.size());

        ComponentResult component = components.get(1);
        Assertions.assertEquals("Intel(R) Corporation", component.getManufacturer());
        Assertions.assertEquals("Intel(R) Core(TM) i5-7300U CPU @ 2.60GHz", component.getModel());

        component = components.get(2);
        Assertions.assertEquals("BIOS", component.getModel());
        Assertions.assertEquals(DeviceInfoEnums.NOT_SPECIFIED, component.getSerialNumber());
        Assertions.assertEquals("DNKBLi5v.86A.0019.2017.0804.1146", component.getRevisionNumber());

        PlatformCertificateDetails details = PlatformCertificateDetails.of(platformCert, List.of());
        Assertions.assertEquals(2, details.platformProperties().size());
        Assertions.assertEquals("https://www.intel.com/platformproperties.xml", details.platformPropertiesUri().uri());
        assertIntelTbbSecurityAssertions(details.tbbSecurityAssertions());
    }

    /**
     * Tests a v1 platform configuration's component revision and address, and the TBB security assertions.
     *
     * @throws IOException        if an IO error occurs during processing
     * @throws URISyntaxException if there is a problem constructing the cert's URI
     */
    @Test
    public final void testPlatformConfiguration4() throws IOException, URISyntaxException {
        PlatformCredential platformCert = credential(TEST_PLATFORM_CERT2_4);
        List<ComponentResult> components = PlatformComponentResults.build(platformCert);
        final int expectedComponentsSize = 7;
        Assertions.assertEquals(expectedComponentsSize, components.size());

        Assertions.assertEquals("NUC7i5DNB", components.get(0).getModel());
        Assertions.assertEquals("J57626-401", components.get(0).getRevisionNumber());

        final int component7Position = 6;
        ComponentResult component = components.get(component7Position);
        Assertions.assertFalse(component.getComponentAddresses().isEmpty());
        Assertions.assertEquals("8c:0f:6f:72:c6:c5", component.getComponentAddresses().get(0).getAddressValueString());
        Assertions.assertEquals("ethernet mac", component.getComponentAddresses().get(0).getAddressTypeString());

        PlatformCertificateDetails details = PlatformCertificateDetails.of(platformCert, List.of());
        Assertions.assertEquals(2, details.platformProperties().size());
        Assertions.assertEquals("https://www.intel.com/platformproperties.xml", details.platformPropertiesUri().uri());
        assertIntelTbbSecurityAssertions(details.tbbSecurityAssertions());
    }

    /**
     * Tests a v2 platform configuration's component class and platform properties.
     *
     * @throws IOException        if an IO error occurs during processing
     * @throws URISyntaxException if there is a problem constructing the cert's URI
     */
    @Test
    public final void testPlatformConfiguration5() throws IOException, URISyntaxException {
        PlatformCredential platformCert = credential(TEST_PLATFORM_CERT2_SPEC2);
        List<ComponentResult> components = PlatformComponentResults.build(platformCert);
        final int component6Position = 5;
        Assertions.assertTrue(components.get(component6Position).isVersion2());

        Assertions.assertEquals(List.of(new PlatformCertificateDetails.PropertyRow("AMT", "true", null),
                        new PlatformCertificateDetails.PropertyRow("vPro Enabled", "true", null),
                        new PlatformCertificateDetails.PropertyRow("DropShip Enabled", "false", null)),
                PlatformCertificateDetails.of(platformCert, List.of()).platformProperties());
    }

    /**
     * Tests a v2 platform configuration's platform properties URI.
     *
     * @throws IOException        if an IO error occurs during processing
     * @throws URISyntaxException if there is a problem constructing the cert's URI
     */
    @Test
    public final void testPlatformConfiguration6() throws IOException, URISyntaxException {
        PlatformCertificateDetails details = PlatformCertificateDetails.of(credential(TEST_BASE_PLATFORM_CERT_1),
                List.of());
        Assertions.assertEquals("https://www.intel.com/platformproperties.xml", details.platformPropertiesUri().uri());
    }

    private static void assertIntelTbbSecurityAssertions(final PlatformCertificateDetails.TbbAssertions tbb) {
        Assertions.assertNotNull(tbb);
        Assertions.assertEquals("3.1", tbb.commonCriteria().version());
        Assertions.assertEquals("1.2.3.4.5.6", tbb.commonCriteria().profileOid());
        Assertions.assertEquals("140-2", tbb.fips().version());
        Assertions.assertEquals("https://www.intel.com/isocertification.pdf", tbb.iso9000Uri());
    }

    private PlatformCredential credential(final String resource) throws IOException, URISyntaxException {
        URL url = this.getClass().getResource(resource);
        Assertions.assertNotNull(url, resource);
        return new PlatformCredential(Paths.get(url.toURI()));
    }

    /**
     * Tests Platform Configuration Values. View platform Properties
     *
     * @throws URISyntaxException if there is a problem constructing the cert's URI
     * @throws IOException        if there is a problem reading the cert file
     */
    @Test
    public final void testSmallNewPlatformCredential() throws URISyntaxException, IOException {
        Path path = Paths.get(this.getClass().getResource(
                "/validation/platform_credentials_2/small_attribute_cert_2187.pem").toURI());
        PlatformCredential credential = new PlatformCredential(path);
        Assertions.assertNotNull(credential);
    }

    /**
     * Tests Platform Configuration Values. View platform Properties
     *
     * @throws IOException        if an IO error occurs during processing
     * @throws URISyntaxException if there is a problem constructing the cert's URI
     */
    @Test
    public final void testMediumNewPlatformCredential() throws URISyntaxException, IOException {
        Path path = Paths.get(this.getClass().getResource(
                "/validation/platform_credentials_2/medium_attribute_cert_2187.pem").toURI());
        PlatformCredential credential = new PlatformCredential(path);
        Assertions.assertNotNull(credential);
    }

    /**
     * Tests Platform Configuration Values. View platform Properties
     *
     * @throws IOException        if an IO error occurs during processing
     * @throws URISyntaxException if there is a problem constructing the cert's URI
     */
    @Test
    public final void testLargeNewPlatformCredential() throws URISyntaxException, IOException {
        Path path = Paths.get(this.getClass().getResource(
                "/validation/platform_credentials_2/large_attribute_cert_2187.pem").toURI());
        PlatformCredential credential = new PlatformCredential(path);
        Assertions.assertNotNull(credential);
    }

    /**
     * Tests Platform Configuration Values. View platform Properties
     *
     * @throws IOException        if an IO error occurs during processing
     * @throws URISyntaxException if there is a problem constructing the cert's URI
     */
    @Test
    public final void testFlawedNewPlatformCredential() throws URISyntaxException, IOException {
        Path path = Paths.get(this.getClass().getResource(
                "/validation/platform_credentials_2/flawed_attribute_cert_2187.pem").toURI());
        PlatformCredential credential = new PlatformCredential(path);
        Assertions.assertNotNull(credential);
    }

    /**
     * Tests that a platform certificate can be parsed from a PEM file in which an
     * attribute certificate is followed by its issuing CA certificate.
     *
     * @throws IOException        if there is a problem reading the cert file
     * @throws URISyntaxException if there is a problem constructing the cert's URI
     */
    @Test
    public final void testPlatformCredentialBundledBeforeCaCert() throws IOException, URISyntaxException {
        assertBundleParsesToStandalonePlatformCredential(TEST_PLATFORM_CERT_WITH_CA_BUNDLE);
    }

    /**
     * Tests that a platform certificate can be parsed from a PEM file in which a CA
     * certificate is placed before an attribute certificate.
     *
     * @throws IOException        if there is a problem reading the cert file
     * @throws URISyntaxException if there is a problem constructing the cert's URI
     */
    @Test
    public final void testPlatformCredentialBundledAfterCaCert() throws IOException, URISyntaxException {
        assertBundleParsesToStandalonePlatformCredential(TEST_CA_WITH_PLATFORM_CERT_BUNDLE);
    }

    /**
     * Tests that the identity claim path (parseWithPossibleHeader) can extract the platform
     * certificate from a PEM bundle that also contains a CA certificate.
     *
     * @throws IOException        if there is a problem reading the cert file
     * @throws URISyntaxException if there is a problem constructing the cert's URI
     */
    @Test
    public final void testParseWithPossibleHeaderBundledWithCaCert() throws IOException, URISyntaxException {
        Path standalonePath = Paths.get(this.getClass().getResource(TEST_PLATFORM_CERT2_1).toURI());
        Path bundlePath = Paths.get(this.getClass().getResource(TEST_PLATFORM_CERT_WITH_CA_BUNDLE).toURI());

        PlatformCredential credential = PlatformCredential.parseWithPossibleHeader(
                Files.readAllBytes(bundlePath));

        Assertions.assertNotNull(credential);
        Assertions.assertEquals(new PlatformCredential(standalonePath).getCertificateHash(),
                credential.getCertificateHash());
    }

    private void assertBundleParsesToStandalonePlatformCredential(final String bundleResource)
            throws IOException, URISyntaxException {
        Path standalonePath = Paths.get(this.getClass().getResource(TEST_PLATFORM_CERT2_1).toURI());
        Path bundlePath = Paths.get(this.getClass().getResource(bundleResource).toURI());

        PlatformCredential expected = new PlatformCredential(standalonePath);
        PlatformCredential actual = new PlatformCredential(bundlePath);

        Assertions.assertEquals(expected.getSerialNumber(), actual.getSerialNumber());
        Assertions.assertEquals(expected.getPlatformSerial(), actual.getPlatformSerial());
        Assertions.assertEquals(expected.getCertificateHash(), actual.getCertificateHash());
    }
}
