package hirs.attestationca.persist.entity.userdefined.certificate;

import org.bouncycastle.asn1.ASN1Encodable;
import org.bouncycastle.asn1.ASN1Sequence;
import org.bouncycastle.asn1.ASN1String;
import org.bouncycastle.asn1.x500.RDN;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.Target;
import org.bouncycastle.asn1.x509.Targets;
import org.bouncycastle.cert.X509CertificateHolder;
import paccor.cert.PlatformCertificate;
import paccor.tcg.credential.CertificateIdentifier;
import paccor.tcg.credential.TCGObjectIdentifier;
import paccor.tcg.credential.TraitMap;

import java.io.IOException;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The EK certificates a platform certificate references besides its holder.
 * <ul>
 *     <li>Platform Certificate Profile 2.x: the cryptographicAnchors attribute's traits of category
 *     tcg-tr-cat-EKCertificate, each a CertificateIdentifier (sections 3.3.15 and 4.2.2).
 *     {@code CertificateIdentifier ::= SEQUENCE { hashedCertIdentifier [0] IMPLICIT HashedCertificateIdentifier
 *     OPTIONAL, genericCertIdentifier [1] IMPLICIT IssuerSerial OPTIONAL }}</li>
 *     <li>Platform Certificate Profile 1.1: the targets of the Targeting Information extension, "references to
 *     additional EK certificates not included in the Holder field". Each is a targetName whose serialNumber RDN
 *     holds the EK certificate's serial number (section 3.2.9).</li>
 * </ul>
 */
public final class EndorsementCredentialReferences {

    private static final int HEXADECIMAL = 16;

    private EndorsementCredentialReferences() {
    }

    /**
     * Whether the certificate references any EK certificate in its cryptographic anchors or Targeting Information.
     *
     * @param certificate the platform certificate
     * @return true if it does
     */
    public static boolean present(final PlatformCertificate certificate) {
        return !anchors(certificate).isEmpty() || !targetNames(certificate).isEmpty();
    }

    /**
     * Whether the certificate references the EK certificate in its cryptographic anchors or Targeting Information.
     *
     * @param certificate            the platform certificate
     * @param endorsementCertificate the EK certificate
     * @return true if it does
     */
    public static boolean references(final PlatformCertificate certificate,
                                     final X509CertificateHolder endorsementCertificate) {
        return anchorsReference(certificate, endorsementCertificate)
                || targetNames(certificate).stream().anyMatch(name -> matches(name, endorsementCertificate));
    }

    /**
     * The serial numbers of the EK certificates the certificate references by serial number. An
     * EK certificate referenced only by a hash over its signature has none.
     *
     * @param certificate the platform certificate
     * @return the serial numbers
     */
    public static List<BigInteger> serialNumbers(final PlatformCertificate certificate) {
        Stream<BigInteger> anchorSerials = anchors(certificate).stream()
                .map(CertificateIdentifier::getGenericCertIdentifier)
                .flatMap(Stream::ofNullable)
                .map(issuerSerial -> issuerSerial.getSerial().getValue());
        Stream<BigInteger> targetSerials = targetNames(certificate).stream()
                .flatMap(name -> serialNumberValues(name).stream())
                .flatMap(value -> Stream.of(parse(value, BigInteger.TEN.intValue()), parse(value, HEXADECIMAL)))
                .flatMap(Optional::stream);
        return Stream.concat(anchorSerials, targetSerials).distinct().toList();
    }

    /**
     * The certificate identifiers of the cryptographicAnchors traits of category tcg-tr-cat-EKCertificate.
     *
     * @param certificate the platform certificate
     * @return the identifiers
     */
    private static List<CertificateIdentifier> anchors(final PlatformCertificate certificate) {
        return Optional.ofNullable(certificate.traitMap(TCGObjectIdentifier.tcgAtCryptographicAnchors))
                .map(TraitMap::flattenTraits).orElse(List.of()).stream()
                .filter(trait -> TCGObjectIdentifier.tcgTrCatEkCertificate.equals(trait.getTraitCategory()))
                .map(trait -> trait.getTraitValue() instanceof CertificateIdentifier identifier ? identifier : null)
                .flatMap(Stream::ofNullable)
                .toList();
    }

    /**
     * The directory names of the Targeting Information extension's targets (RFC 5755, section 4.3.2):
     * {@code SEQUENCE OF Targets}, {@code Targets ::= SEQUENCE OF Target},
     * {@code Target ::= CHOICE { targetName [0] GeneralName, ... }}.
     *
     * @param certificate the platform certificate
     * @return the names
     */
    private static List<X500Name> targetNames(final PlatformCertificate certificate) {
        return Optional.ofNullable(certificate.extractExtensions())
                .map(extensions -> extensions.getExtension(Extension.targetInformation))
                .map(Extension::getParsedValue)
                .map(ASN1Sequence::getInstance).stream()
                .flatMap(sequence -> Arrays.stream(sequence.toArray()))
                .flatMap(element -> element instanceof ASN1Sequence targets
                        ? Arrays.stream(Targets.getInstance(targets).getTargets())
                        : Stream.of(Target.getInstance(element)))
                .map(Target::getTargetName)
                .flatMap(Stream::ofNullable)
                .filter(name -> name.getTagNo() == GeneralName.directoryName)
                .map(name -> X500Name.getInstance(name.getName()))
                .toList();
    }

    /**
     * Whether a cryptographicAnchors identifier identifies the EK certificate:
     * a hashed identifier must be the hash over its signature, and a generic identifier its issuer and
     * serial number. When an identifier holds both, both must match.
     *
     * @param certificate            the platform certificate
     * @param endorsementCertificate the EK certificate
     * @return true if one identifies it
     */
    private static boolean anchorsReference(final PlatformCertificate certificate,
                                            final X509CertificateHolder endorsementCertificate) {
        List<CertificateIdentifier> anchors = anchors(certificate);
        if (anchors.isEmpty()) {
            return false;
        }
        try {
            PlatformCertificate endorsement = PlatformCertificate.fromPublicKeyCertificate(
                    endorsementCertificate.getEncoded());
            return endorsement != null && anchors.stream().anyMatch(endorsement::identifies);
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Whether a Targeting Information target names the EK certificate: its serialNumber RDN holds the certificate's
     * serial number, in decimal or hexadecimal, and its other RDNs are the certificate's subject.
     *
     * @param target                 the target's directory name
     * @param endorsementCertificate the EK certificate
     * @return true if it names it
     */
    private static boolean matches(final X500Name target, final X509CertificateHolder endorsementCertificate) {
        BigInteger serial = endorsementCertificate.getSerialNumber();
        boolean serialMatches = serialNumberValues(target).stream()
                .anyMatch(value -> parse(value, BigInteger.TEN.intValue()).filter(serial::equals).isPresent()
                        || parse(value, HEXADECIMAL).filter(serial::equals).isPresent());
        return serialMatches && withoutSerialNumber(target).equals(withoutSerialNumber(
                endorsementCertificate.getSubject()));
    }

    /**
     * The values of a name's serialNumber RDNs.
     *
     * @param name the name
     * @return the values
     */
    private static List<String> serialNumberValues(final X500Name name) {
        return Arrays.stream(name.getRDNs(BCStyle.SERIALNUMBER))
                .map(rdn -> rdn.getFirst().getValue())
                .map(EndorsementCredentialReferences::text)
                .toList();
    }

    /**
     * A name without its serialNumber RDNs.
     *
     * @param name the name, possibly empty
     * @return the name without them
     */
    private static X500Name withoutSerialNumber(final X500Name name) {
        return new X500Name(Arrays.stream(name.getRDNs())
                .filter(rdn -> !BCStyle.SERIALNUMBER.equals(rdn.getFirst().getType()))
                .toArray(RDN[]::new));
    }

    /**
     * The text of an RDN value.
     *
     * @param value the value
     * @return its text
     */
    private static String text(final ASN1Encodable value) {
        return value instanceof ASN1String string ? string.getString() : value.toString();
    }

    /**
     * Reads a serial number, ignoring colons and a 0x prefix in hexadecimal.
     *
     * @param value the text
     * @param radix 10 or 16
     * @return the number, or empty if the text is not one in that radix
     */
    private static Optional<BigInteger> parse(final String value, final int radix) {
        String digits = value.trim();
        if (radix == HEXADECIMAL) {
            digits = digits.replace(":", "").replaceFirst("^0[xX]", "");
        }
        try {
            return Optional.of(new BigInteger(digits, radix));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
