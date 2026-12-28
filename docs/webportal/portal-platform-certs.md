---
title: Platform Certificates
---

# ACA Portal: Platform Certificates Page

The **Platform Certificates** page is used to upload, download, delete, and view 
[Platform Certificates](../background/inputs/platform-cert.md).

<img src= "../../images/portal-plat.png" alt="Portal Platform Cert page" style="border: 2px solid grey;" class="portal-wide">

Just as the TPM uses an EK Credential to establish trust, the Platform Certificate is used
to validate the platform itself. The ACA requires that the Platform Certificate's certificate
chain is uploaded via the Trust Chain page of the ACA prior to performing any validation of Platform Certificate.

The user can view the uploaded Platform Certificate by clicking the
<img src="../../images/portal-clipboard.png" alt="clipboard" width="20" height="20" style="vertical-align:middle;">
icon under the `Options` tab, which will give the user a variety of details about the 
manufacturer of the device and the components contained within:

<img src= "../../images/portal-plat-cert.png" alt="Portal Platform Cert details" style="border: 2px solid grey;" class="portal-wide">

!!! note

    When a Platform Certificate's signature is validated via the Trust Chain, a 
    <img src="../../images/portal-green-check.png" alt="clipboard" width="20" height="20" style="vertical-align:middle;">
    icon will appear in the Issuer section. If any certificate is missing the chain, a
    <img src="../../images/portal-red-error.png" alt="clipboard" width="20" height="20" style="vertical-align:middle;">
    icon will appear instead.

The ACA accepts Platform Certificates of the TCG Platform Certificate Profile 1.x and 2.x, as attribute certificates
or (2.x) public key certificates, as Base, Delta and Rebase certificates. A platform has one Base certificate; a
Rebase may follow it.

A Platform Certificate is bound to an EK Credential when it references the EK Credential. Via an attribute certificate's
holder. Or the certificate lists it among its cryptographic anchors (Profile 2.x, by issuer and serial number
or by a hash over its signature) or in its Targeting Information extension (Profile 1.1). A public key certificate has
no holder, so it is bound only through its cryptographic anchors. The ACA validates the Platform Certificates bound to
the EK Credential the device presents.

Fields of particular note when viewing a Platform Credential: 

- `Certificate Kind` and `Platform Certificate Profile` show whether the certificate is an attribute or a public key
certificate, and the profile and TCG credential specification versions it follows.
- The `Holder` field contains the issuer and serial number of the certificate an attribute certificate names: the EK
Credential, or for a Profile 1.1 Delta the certificate it updates. The serial number hyperlinks to that certificate
when it is in the ACA. A public key certificate has no holder. The field links to an EK Credential its cryptographic
anchors reference by issuer and serial number.
- `Previous Platform Certificates` lists the certificates a Delta or Rebase builds on, linked when they are in the ACA.
- The `System Platform Information` field contains the platform's manufacturer, model, version and serial number.
The system information is defined by SMBIOS and adopted by most major computer manufacturers.
- The `Components` section contains information about components within, to include manufacturer, 
model, serial number, and revision. `All traits` lists every trait of a component as the certificate states it.

For more information on Platform Certificates, see the
[Platform Certificate](../background/inputs/platform-cert.md) page. 
