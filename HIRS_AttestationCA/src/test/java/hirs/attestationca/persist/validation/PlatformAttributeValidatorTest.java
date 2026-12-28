package hirs.attestationca.persist.validation;

import hirs.attestationca.persist.entity.manager.ComponentAttributeRepository;
import hirs.attestationca.persist.entity.manager.ComponentResultRepository;
import hirs.attestationca.persist.entity.userdefined.certificate.ComponentResult;
import hirs.attestationca.persist.entity.userdefined.certificate.EndorsementCredential;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import hirs.attestationca.persist.entity.userdefined.certificate.attributes.ComponentAttributeResult;
import hirs.attestationca.persist.entity.userdefined.info.FirmwareInfo;
import hirs.attestationca.persist.entity.userdefined.info.HardwareInfo;
import hirs.attestationca.persist.entity.userdefined.info.NetworkInfo;
import hirs.attestationca.persist.entity.userdefined.info.OSInfo;
import hirs.attestationca.persist.entity.userdefined.info.TPMInfo;
import hirs.attestationca.persist.entity.userdefined.report.DeviceInfoReport;
import hirs.attestationca.persist.enums.AppraisalStatus;
import hirs.attestationca.persist.service.PlatformComponentResults;
import hirs.utils.enums.DeviceInfoEnums;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import paccor.io.EncodedObjectReader;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests platform attribute validation through paccor with real certificates.
 */
public class PlatformAttributeValidatorTest {

    private static final String GENERATED = "/validation/generated/";

    private static final String NUC_EK = "/certificates/nuc-2/tpmcert.pem";

    private static final String PC20_BASE = "pc20/base.json";

    private static final String PC20_CURRENT = "pc20/current.json";

    private static final String PC11_BASE = "pc11/base.json";

    private static final String PC11_CURRENT = "pc11/current.json";

    private static final String NUC_MANUFACTURER = "Intel Corporation";

    private static final String NUC_MODEL = "DE3815TYKH";

    private static final String NUC_VERSION = "H26998-402";

    private static final String NUC_SERIAL = "GETY421001GV";

    private static final String CI_PROFILES = "/hirs/validation/ci_profiles/";

    private static final String CI_LAPTOP_CERT = "/hirs/validation/ci_profiles/default/laptop.default.1.base.cer";

    private static final String CI_LAPTOP_MANIFEST = "/hirs/validation/ci_profiles/default/laptop_default_hw.json";

    private static final String EXTRA_DRIVE = """
            {
                "COMPONENTCLASS": {
                    "COMPONENTCLASSREGISTRY": "2.23.133.18.3.1",
                    "COMPONENTCLASSVALUE": "00070002"
                },
                "MANUFACTURER": "Samsung",
                "MODEL": "SSD 870 EVO",
                "SERIAL": "S6PNNX0T123456"
            },""";

    private static final PlatformAttributeValidator.Policy DEFAULT_POLICY =
            new PlatformAttributeValidator.Policy(false, false, true, false);

    private static final PlatformAttributeValidator.Policy EXACT_POLICY =
            new PlatformAttributeValidator.Policy(false, false, false, false);

    private ComponentResultRepository componentResultRepository;

    private ComponentAttributeRepository componentAttributeRepository;

    private final List<ComponentResult> savedComponents = new ArrayList<>();

    /**
     * Gives each test empty repositories: component results are added by {@link #platformCredential}.
     */
    @BeforeEach
    public void setUp() {
        componentResultRepository = mock(ComponentResultRepository.class);
        componentAttributeRepository = mock(ComponentAttributeRepository.class);
        savedComponents.clear();
        when(componentResultRepository.findByCertificateSerialNumberAndBoardSerialNumber(anyString(), anyString()))
                .thenAnswer(invocation -> savedComponents.stream()
                        .filter(row -> row.getCertificateSerialNumber().equals(invocation.getArgument(0)))
                        .toList());
    }

    /**
     * Tests that a Platform Certificate 2.0 base, attribute or public-key certificate, passes on the platform it
     * describes.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void pc20BaseMatchesItsPlatform() throws Exception {
        assertPasses(validate(nucHardware(NUC_SERIAL, DeviceInfoEnums.NOT_SPECIFIED), manifest(PC20_BASE),
                DEFAULT_POLICY, "pc20_base_ac.pem"));
        assertPasses(validate(nucHardware(NUC_SERIAL, DeviceInfoEnums.NOT_SPECIFIED), manifest(PC20_BASE),
                DEFAULT_POLICY, "pc20_base_pkc.pem"));
    }

    /**
     * Tests that the platform serial may match the device's baseboard serial instead of its system serial.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void platformSerialMayMatchTheBaseboardSerial() throws Exception {
        assertPasses(validate(nucHardware("To Be Filled By O.E.M.", NUC_SERIAL), manifest(PC20_BASE),
                DEFAULT_POLICY, "pc20_base_ac.pem"));
    }

    /**
     * Tests that a platform serial matching neither the system nor the baseboard serial fails.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void unmatchedPlatformSerialFails() throws Exception {
        AppraisalStatus result = validate(nucHardware("zzz", "bbb"), manifest(PC20_BASE), DEFAULT_POLICY,
                "pc20_base_ac.pem");
        assertEquals(AppraisalStatus.Status.FAIL, result.getAppStatus());
        assertEquals(String.format("Platform serial did not match%n"), result.getMessage());
    }

    /**
     * Tests that a different platform manufacturer fails, and that a version the device does not report is not
     * compared.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void manufacturerIsComparedAndAnUnreportedVersionIsNot() throws Exception {
        assertPasses(validate(new HardwareInfo(NUC_MANUFACTURER, NUC_MODEL, DeviceInfoEnums.NOT_SPECIFIED,
                NUC_SERIAL, DeviceInfoEnums.NOT_SPECIFIED, DeviceInfoEnums.NOT_SPECIFIED), manifest(PC20_BASE),
                DEFAULT_POLICY, "pc20_base_ac.pem"));
        AppraisalStatus result = validate(new HardwareInfo("Other Corporation", NUC_MODEL, NUC_VERSION,
                NUC_SERIAL, DeviceInfoEnums.NOT_SPECIFIED, DeviceInfoEnums.NOT_SPECIFIED), manifest(PC20_BASE),
                DEFAULT_POLICY, "pc20_base_ac.pem");
        assertEquals(AppraisalStatus.Status.FAIL, result.getAppStatus());
        assertEquals(String.format("Platform manufacturer did not match%n"), result.getMessage());
    }

    /**
     * Tests that a base fails on a platform whose memory module was replaced, recording the module's serial as the
     * mismatched attribute of its component result.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void replacedComponentFailsWithItsMismatchedAttribute() throws Exception {
        AppraisalStatus result = validate(nucHardware(NUC_SERIAL, DeviceInfoEnums.NOT_SPECIFIED),
                manifest(PC20_CURRENT), DEFAULT_POLICY, "pc20_base_ac.pem");
        assertEquals(AppraisalStatus.Status.FAIL, result.getAppStatus());
        assertTrue(result.getMessage().contains("There are 1 certified component(s) not found on the device"),
                result.getMessage());

        List<ComponentAttributeResult> saved = savedAttributeResults();
        assertEquals(1, saved.size());
        ComponentAttributeResult serial = saved.get(0);
        assertEquals(ComponentResult.ATTRIBUTE_SERIAL, serial.getAttribute());
        assertEquals("1F2E3D4C", serial.getExpectedValue());
        assertEquals("5A6B7C8D", serial.getActualValue());
        ComponentResult memory = savedComponents.stream()
                .filter(row -> row.getId().equals(serial.getComponentId()))
                .findFirst()
                .orElseThrow();
        assertEquals("Kingston", memory.getManufacturer());
    }

    /**
     * Tests that the delta and rebase chains pass on the platform after the memory module was replaced.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void pc20ChainsMatchTheCurrentPlatform() throws Exception {
        assertPasses(validate(nucHardware(NUC_SERIAL, DeviceInfoEnums.NOT_SPECIFIED), manifest(PC20_CURRENT),
                DEFAULT_POLICY, "pc20_base_ac.pem", "pc20_delta.pem"));
        assertPasses(validate(nucHardware(NUC_SERIAL, DeviceInfoEnums.NOT_SPECIFIED), manifest(PC20_CURRENT),
                DEFAULT_POLICY, "pc20_rebase.pem", "pc20_base_ac.pem", "pc20_delta.pem"));
    }

    /**
     * Tests that a rebase fails without the base its delta builds on. The delta builds on nothing in the chain.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void rebaseWithoutItsBaseFails() throws Exception {
        AppraisalStatus result = validate(nucHardware(NUC_SERIAL, DeviceInfoEnums.NOT_SPECIFIED),
                manifest(PC20_CURRENT), DEFAULT_POLICY, "pc20_rebase.pem", "pc20_delta.pem");
        assertEquals(AppraisalStatus.Status.FAIL, result.getAppStatus(), result.getMessage());
        assertTrue(result.getMessage().contains("does not build on the base or another delta"), result.getMessage());
    }

    /**
     * Tests that a delta fails with an impostor base.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void deltaWithImpostorBaseFails() throws Exception {
        AppraisalStatus result = validate(nucHardware(NUC_SERIAL, DeviceInfoEnums.NOT_SPECIFIED),
                manifest(PC20_CURRENT), DEFAULT_POLICY, "neg_chain_impostor_base.pem", "pc20_delta.pem");
        assertEquals(AppraisalStatus.Status.FAIL, result.getAppStatus(), result.getMessage());
        assertTrue(result.getMessage().contains("does not build on the base or another delta"), result.getMessage());
    }

    /**
     * Tests that a delta fails when removing a component its base does not have.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void unapplicableDeltaFails() throws Exception {
        AppraisalStatus result = validate(nucHardware(NUC_SERIAL, DeviceInfoEnums.NOT_SPECIFIED),
                manifest(PC20_CURRENT), DEFAULT_POLICY, "pc20_base_ac.pem", "neg_delta_unapplicable.pem");
        assertEquals(AppraisalStatus.Status.FAIL, result.getAppStatus(), result.getMessage());
        assertTrue(result.getMessage().contains("delta components could not be applied"), result.getMessage());
    }

    /**
     * Tests that the Platform Certificate 1.1 base and its delta pass on their platforms.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void pc11BaseAndChainMatchTheirPlatforms() throws Exception {
        assertPasses(validate(nucHardware(NUC_SERIAL, DeviceInfoEnums.NOT_SPECIFIED), manifest(PC11_BASE),
                DEFAULT_POLICY, "pc11_base.pem"));
        assertPasses(validate(nucHardware(NUC_SERIAL, DeviceInfoEnums.NOT_SPECIFIED), manifest(PC11_CURRENT),
                DEFAULT_POLICY, "pc11_base.pem", "pc11_delta.pem"));
    }

    /**
     * Tests that a device component the certificate does not list passes by default and fails when the policy
     * requires an exact match; a certified component missing from the device always fails.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void uncertifiedDeviceComponentsFollowThePolicy() throws Exception {
        String withDrive = manifest(PC20_BASE).replaceFirst("\"COMPONENTS\": \\[", "\"COMPONENTS\": [" + EXTRA_DRIVE);
        HardwareInfo hardware = nucHardware(NUC_SERIAL, DeviceInfoEnums.NOT_SPECIFIED);

        assertPasses(validate(hardware, withDrive, DEFAULT_POLICY, "pc20_base_ac.pem"));

        AppraisalStatus exact = validate(hardware, withDrive, EXACT_POLICY, "pc20_base_ac.pem");
        assertEquals(AppraisalStatus.Status.FAIL, exact.getAppStatus());
        assertTrue(exact.getMessage().contains("There are 1 device component(s) not listed in the platform "
                + "certificate(s)"), exact.getMessage());
        verify(componentAttributeRepository, never()).save(any());

        AppraisalStatus missing = validate(hardware, manifest(PC20_CURRENT), DEFAULT_POLICY, "pc20_base_ac.pem");
        assertEquals(AppraisalStatus.Status.FAIL, missing.getAppStatus());
    }

    /**
     * Tests that a changed component revision fails unless the policy ignores revisions.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void changedRevisionFollowsThePolicy() throws Exception {
        String newStepping = manifest(PC20_BASE).replace("\"REVISION\": \"C0\"", "\"REVISION\": \"D0\"");
        HardwareInfo hardware = nucHardware(NUC_SERIAL, DeviceInfoEnums.NOT_SPECIFIED);

        AppraisalStatus result = validate(hardware, newStepping, DEFAULT_POLICY, "pc20_base_ac.pem");
        assertEquals(AppraisalStatus.Status.FAIL, result.getAppStatus());
        assertEquals(ComponentResult.ATTRIBUTE_REVISION, savedAttributeResults().get(0).getAttribute());

        assertPasses(validate(hardware, newStepping, new PlatformAttributeValidator.Policy(true, false, true, false),
                "pc20_base_ac.pem"));
    }

    /**
     * Tests that a device that reported no components cannot be validated.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void deviceWithoutComponentsFails() throws Exception {
        AppraisalStatus result = validate(nucHardware(NUC_SERIAL, DeviceInfoEnums.NOT_SPECIFIED), null,
                DEFAULT_POLICY, "pc20_base_ac.pem");
        assertEquals(AppraisalStatus.Status.FAIL, result.getAppStatus());
        assertEquals(PlatformAttributeValidator.NO_COMPONENTS, result.getMessage());
    }

    /**
     * Tests that attributes cannot be validated without a device info report.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void validationNeedsADeviceInfoReport() throws Exception {
        AppraisalStatus result = CredentialValidator.validatePlatformCredentialAttributes(
                platformCredential("pc20_base_ac.pem"), List.of(), null, endorsementCredential(NUC_EK),
                caCertificates(), componentResultRepository, componentAttributeRepository, UUID.randomUUID(),
                DEFAULT_POLICY);
        assertEquals(AppraisalStatus.Status.FAIL, result.getAppStatus());
        assertEquals("Can't validate platform credential attributes without a device info report",
                result.getMessage());
    }

    /**
     * Tests the CI default laptop profile: a Platform Certificate 2.0 from the paccor scripts and the hardware JSON
     * they collected.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void ciDefaultLaptopProfilePasses() throws Exception {
        PlatformCredential pc = new PlatformCredential(path(CI_LAPTOP_CERT));
        savedComponents.addAll(withIds(PlatformComponentResults.build(pc)));
        DeviceInfoReport report = deviceReport(new HardwareInfo("Dell Inc.", "Latitude 5580",
                DeviceInfoEnums.NOT_SPECIFIED, "56LMWD2", "56LMWD2", "/56LMWD2/TW320707A30298/"),
                Files.readString(path(CI_LAPTOP_MANIFEST)));
        assertPasses(PlatformAttributeValidator.validate(pc, List.of(), report, List.of(),
                componentResultRepository, componentAttributeRepository, UUID.randomUUID(), DEFAULT_POLICY));
    }

    /**
     * Tests the first platform certificate system test (.ci/system-tests/tests/platform_cert_tests.sh): on the CI
     * laptop, a base certificate with a delta that adds a memory module passes.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void ciDeltaAddingMemoryPasses() throws Exception {
        assertPasses(validateCiProfile(DEFAULT_POLICY, "deltaPlatMem/laptop_base_platform_cert_addMem.crt",
                "deltaPlatMem/laptop_deltaPlatCert_addMem.crt"));
    }

    /**
     * Tests the second platform certificate system test: a certificate that lacks one of the laptop's memory modules
     * passes because uncertified device components are allowed by default, and fails when they are not.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void ciCertificateMissingMemoryPassesWhenUncertifiedComponentsAreAllowed() throws Exception {
        assertPasses(validateCiProfile(DEFAULT_POLICY, "platCertLight/laptop_platCertLight_base_platform.crt"));
        AppraisalStatus exact = validateCiProfile(EXACT_POLICY, "platCertLight/laptop_platCertLight_base_platform.crt");
        assertEquals(AppraisalStatus.Status.FAIL, exact.getAppStatus(), exact.getMessage());
        assertTrue(exact.getMessage().contains("Component not certified: class=00060001"), exact.getMessage());
    }

    /**
     * Tests the third platform certificate system test: a delta that states the wrong memory module fails.
     *
     * @throws Exception if a test pattern cannot be read
     */
    @Test
    public void ciDeltaWithWrongMemoryFails() throws Exception {
        AppraisalStatus result = validateCiProfile(DEFAULT_POLICY, "badDeltaMem/laptop_badDeltaMem_base.crt",
                "badDeltaMem/laptop_badDeltaMem_delta.crt");
        assertEquals(AppraisalStatus.Status.FAIL, result.getAppStatus(), result.getMessage());
        assertTrue(result.getMessage().contains("Component not found: class=00060001"), result.getMessage());
    }

    /**
     * Validates a CI profile as the ACA does: each certificate first (signature by the CI CA, trust, specification;
     * expired certificates accepted, so the test does not depend on the date), then the attributes of the chain.
     *
     * @param policy the attribute validation policy
     * @param base   the base certificate, under ci_profiles
     * @param deltas the delta certificates, under ci_profiles
     * @return the attribute validation result
     * @throws Exception if a test pattern cannot be read
     */
    private AppraisalStatus validateCiProfile(final PlatformAttributeValidator.Policy policy, final String base,
                                              final String... deltas) throws Exception {
        PlatformCredential baseCredential = ciCredential(base);
        List<PlatformCredential> chain = new ArrayList<>();
        for (String delta : deltas) {
            chain.add(ciCredential(delta));
        }
        X509CertificateHolder ca = EncodedObjectReader.certificate(new File(path(CI_PROFILES + "ca.crt").toUri()))
                .orElseThrow();
        KeyStore trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
        trustStore.load(null, null);
        trustStore.setCertificateEntry("ci-ca", new JcaX509CertificateConverter().getCertificate(ca));
        for (PlatformCredential credential : Stream.concat(Stream.of(baseCredential), chain.stream()).toList()) {
            AppraisalStatus verified = CredentialValidator.validatePlatformCredential(credential, trustStore, true);
            assertEquals(AppraisalStatus.Status.PASS, verified.getAppStatus(), verified.getMessage());
        }
        return CredentialValidator.validatePlatformCredentialAttributes(baseCredential, chain,
                deviceReport(ciLaptopHardware(), Files.readString(path(CI_LAPTOP_MANIFEST))),
                endorsementCredential(CI_PROFILES + "ek_cert.der"), List.of(ca),
                componentResultRepository, componentAttributeRepository, UUID.randomUUID(), policy);
    }

    private PlatformCredential ciCredential(final String name) throws IOException, URISyntaxException {
        PlatformCredential pc = new PlatformCredential(path(CI_PROFILES + name));
        savedComponents.addAll(withIds(PlatformComponentResults.build(pc)));
        return pc;
    }

    /**
     * The hardware the CI laptop profile's DMI data describes.
     *
     * @return the hardware
     */
    private static HardwareInfo ciLaptopHardware() {
        return new HardwareInfo("Dell Inc.", "Latitude 5580", DeviceInfoEnums.NOT_SPECIFIED, "56LMWD2", "56LMWD2",
                "/56LMWD2/TW320707A30298/");
    }

    private AppraisalStatus validate(final HardwareInfo hardware, final String paccorOutput,
                                     final PlatformAttributeValidator.Policy policy, final String base,
                                     final String... rest) throws Exception {
        PlatformCredential baseCredential = platformCredential(base);
        List<PlatformCredential> chain = new ArrayList<>();
        for (String name : rest) {
            chain.add(platformCredential(name));
        }
        return CredentialValidator.validatePlatformCredentialAttributes(baseCredential, chain,
                deviceReport(hardware, paccorOutput), endorsementCredential(NUC_EK), caCertificates(),
                componentResultRepository, componentAttributeRepository, UUID.randomUUID(), policy);
    }

    private static void assertPasses(final AppraisalStatus result) {
        assertEquals(AppraisalStatus.Status.PASS, result.getAppStatus(), result.getMessage());
        assertEquals(SupplyChainCredentialValidator.PLATFORM_ATTRIBUTES_VALID, result.getMessage());
    }

    private List<ComponentAttributeResult> savedAttributeResults() {
        ArgumentCaptor<ComponentAttributeResult> saved = ArgumentCaptor.forClass(ComponentAttributeResult.class);
        verify(componentAttributeRepository, atLeastOnce()).save(saved.capture());
        return saved.getAllValues();
    }

    private static HardwareInfo nucHardware(final String systemSerial, final String baseboardSerial) {
        return new HardwareInfo(NUC_MANUFACTURER, NUC_MODEL, NUC_VERSION, systemSerial,
                DeviceInfoEnums.NOT_SPECIFIED, baseboardSerial);
    }

    private static DeviceInfoReport deviceReport(final HardwareInfo hardware, final String paccorOutput) {
        DeviceInfoReport report = new DeviceInfoReport(
                new NetworkInfo("the-device", InetAddress.getLoopbackAddress(), new byte[]{1, 0, 1, 0, 1, 0}),
                new OSInfo(), new FirmwareInfo(), hardware, new TPMInfo());
        report.setPaccorOutputString(paccorOutput);
        return report;
    }

    /**
     * Reads a generated platform certificate and saves its component results, as provisioning does.
     *
     * @param name the certificate, under validation/generated
     * @return the platform credential
     * @throws IOException        if it cannot be read
     * @throws URISyntaxException if there is a problem constructing its URI
     */
    private PlatformCredential platformCredential(final String name) throws IOException, URISyntaxException {
        PlatformCredential pc = new PlatformCredential(path(GENERATED + name));
        savedComponents.addAll(withIds(PlatformComponentResults.build(pc)));
        return pc;
    }

    private static List<ComponentResult> withIds(final List<ComponentResult> rows) {
        rows.forEach(row -> row.setId(UUID.randomUUID()));
        return rows;
    }

    private EndorsementCredential endorsementCredential(final String resource)
            throws IOException, URISyntaxException {
        return new EndorsementCredential(path(resource));
    }

    private List<X509CertificateHolder> caCertificates() throws URISyntaxException {
        List<X509CertificateHolder> certificates = new ArrayList<>();
        for (String name : Arrays.asList("root.crt", "intermediate.crt")) {
            certificates.add(EncodedObjectReader.certificate(new File(path(GENERATED + "pki/" + name).toUri()))
                    .orElseThrow());
        }
        return certificates;
    }

    private String manifest(final String name) throws IOException, URISyntaxException {
        return Files.readString(path(GENERATED + name));
    }

    private Path path(final String resource) throws URISyntaxException {
        return Path.of(Objects.requireNonNull(getClass().getResource(resource), resource).toURI());
    }
}
