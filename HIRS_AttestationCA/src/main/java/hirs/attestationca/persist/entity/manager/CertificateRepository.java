package hirs.attestationca.persist.entity.manager;

import hirs.attestationca.persist.entity.userdefined.Certificate;
import hirs.attestationca.persist.entity.userdefined.certificate.EndorsementCredential;
import hirs.attestationca.persist.entity.userdefined.certificate.IssuedAttestationCertificate;
import hirs.attestationca.persist.entity.userdefined.certificate.PlatformCredential;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.math.BigInteger;
import java.util.List;
import java.util.UUID;

/**
 * Repository interface for managing {@link Certificate} entities in the database.
 *
 * <p>
 * The {@link CertificateRepository} interface extends {@link JpaRepository} to provide basic CRUD operations,
 * including save, find, delete, and query methods. Custom query methods can be defined
 * using Spring Data JPA's query method naming conventions or with the Query annotation.
 * </p>
 */
@Repository
public interface CertificateRepository extends JpaRepository<Certificate, UUID> {

    /**
     * Query that retrieves a {@link Certificate} object using the provided uuid.
     *
     * @param uuid uuid
     * @return a {@link Certificate} object
     */
    @Query(value = "SELECT * FROM Certificate where id = ?1", nativeQuery = true)
    Certificate getCertificate(UUID uuid);

    /**
     * Query that retrieves a list of {@link Certificate} objects using the provided subject and dtype.
     *
     * @param subject subject
     * @param dType   dtype
     * @return a list of {@link Certificate} objects
     */
    @Query(value = "SELECT * FROM Certificate where subject = ?1 AND DTYPE = ?2", nativeQuery = true)
    List<Certificate> findBySubject(String subject, String dType);

    /**
     * Query that retrieves a sorted list of {@link Certificate} objects using the provided subject and dtype.
     *
     * @param subjectSorted subject
     * @param dType         dtype
     * @return a list of sorted {@link Certificate} objects
     */
    @Query(value = "SELECT * FROM Certificate where subjectSorted = ?1 AND  DTYPE = ?2", nativeQuery = true)
    List<Certificate> findBySubjectSorted(String subjectSorted, String dType);

    /**
     * Query that retrieves a list of {@link Certificate} objects using the provided dtype.
     *
     * @param dType dtype
     * @return a list of {@link Certificate} objects
     */
    @Query(value = "SELECT * FROM Certificate where DTYPE = ?1", nativeQuery = true)
    List<Certificate> findByType(String dType);

    /**
     * Query that retrieves a list of {@link Certificate} objects using the provided serial number and dtype.
     *
     * @param serialNumber serial number
     * @param dType        dtype
     * @return a {@link Certificate} object
     */
    @Query(value = "SELECT * FROM Certificate where serialNumber = ?1 AND DTYPE = ?2", nativeQuery = true)
    Certificate findBySerialNumber(BigInteger serialNumber, String dType);

    /**
     * Query that retrieves a certificate using the provided serial number,
     * issuer, and dtype.
     *
     * @param serialNumber serial number
     * @param issuer issuer distinguished name
     * @param dType dtype
     * @return a Certificate object
     */
    @Query(value = "SELECT * FROM Certificate WHERE serialNumber = ?1 AND issuer = ?2 AND DTYPE = ?3",
            nativeQuery = true)
    Certificate findBySerialNumberAndIssuer(BigInteger serialNumber, String issuer, String dType);

    /**
     * Query that retrieves a list of platform credentials using the provided board serial number
     * and a dtype of "Platform Credential".
     *
     * @param boardSerialNumber board serial number
     * @return a list of platform credentials
     */
    @Query(value = "SELECT * FROM Certificate where platformSerial = ?1 AND DTYPE = 'PlatformCredential'",
            nativeQuery = true)
    List<PlatformCredential> byBoardSerialNumber(String boardSerialNumber);

    /**
     * Query that retrieves a platform credential using the provided holder serial number
     * and a dtype of "Platform Credential".
     *
     * @param holderSerialNumber holder serial number
     * @return platform credential
     */
    @Query(value = "SELECT * FROM Certificate where holderSerialNumber = ?1 AND DTYPE = 'PlatformCredential'",
            nativeQuery = true)
    PlatformCredential getPcByHolderSerialNumber(BigInteger holderSerialNumber);

    /**
     * Query that retrieves a list of platform credentials using the provided holder serial number
     * and a dtype of "Platform Credential".
     *
     * @param holderSerialNumber holder serial numberz
     * @return a list of platform credentials
     */
    @Query(value = "SELECT * FROM Certificate where holderSerialNumber = ?1 AND DTYPE = 'PlatformCredential'",
            nativeQuery = true)
    List<PlatformCredential> getByHolderSerialNumber(BigInteger holderSerialNumber);

    /**
     * Query that retrieves the endorsement credentials with the given serial number. Certificates from different
     * issuers may share one.
     *
     * @param serialNumber serial number
     * @return the endorsement credentials with that serial number
     */
    @Query(value = "SELECT * FROM Certificate where serialNumber = ?1 AND DTYPE = 'EndorsementCredential'",
            nativeQuery = true)
    List<EndorsementCredential> getEcsBySerialNumber(BigInteger serialNumber);

    /**
     * Query that retrieves the platform credentials whose cryptographicAnchors attribute or Targeting Information
     * extension references EK certificates.
     *
     * @return the platform credentials
     */
    @Query(value = "SELECT * FROM Certificate where referencesEndorsementCredentials = true "
            + "AND DTYPE = 'PlatformCredential'", nativeQuery = true)
    List<PlatformCredential> getPcReferencingEndorsementCredentials();

    /**
     * Query that retrieves a {@link Certificate} object using the provided certificate hash and dtype.
     *
     * @param certificateHash integer certificate hash
     * @param dType           dtype
     * @return a {@link Certificate} object
     */
    @Query(value = "SELECT * FROM Certificate where certificateHash = ?1 AND DTYPE = ?2", nativeQuery = true)
    Certificate findByCertificateHashAndDType(int certificateHash, String dType);

    /**
     * Query that retrieves an endorssement credential using the provided public key modulus hex value.
     *
     * @param publicKeyModulusHexValue public key modulus hex value
     * @return an endorsement credential
     */
    EndorsementCredential findByPublicKeyModulusHexValue(String publicKeyModulusHexValue);

    /**
     * Query that retrieves a list of  {@link IssuedAttestationCertificate} objects using the provided device id,
     * ldevID value and sort value.
     *
     * @param deviceId device id
     * @param ldevID   is it a LDevId
     * @param sort     sort
     * @return a list of {@link IssuedAttestationCertificate} objects
     */
    List<IssuedAttestationCertificate> findByDeviceIdAndLdevID(UUID deviceId, boolean ldevID, Sort sort);

    /**
     * Query that retrieves a {@link Certificate} object using the provided certificate hash.
     *
     * @param certificateHash integer certificate hash
     * @return a {@link Certificate} object
     */
    Certificate findByCertificateHash(int certificateHash);
}

