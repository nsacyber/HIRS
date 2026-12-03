#!/bin/bash
#####################################################################################
#
# Script to create ACA setup files and configure the hirs_db database.
#
#
#####################################################################################
# Capture location of the script to allow from invocation from any location
SCRIPT_DIR=$( dirname -- "$( readlink -f -- "$0"; )"; )
HIRS_CONF_DIR=/etc/hirs/aca
LOG_FILE_NAME="hirs_aca_install_"$(date +%Y-%m-%d).log 
LOG_DIR="/var/log/hirs/"
LOG_FILE="$LOG_DIR$LOG_FILE_NAME"
HIRS_JSON_DIR="/etc/hirs/aca/default-properties"
ACA_OPT_DIR="/opt/hirs/aca/"
ACA_VERSION_FILE="/opt/hirs/aca/VERSION"
SPRING_PROP_FILE="/etc/hirs/aca/application.properties"
PROP_FILE='../../../HIRS_AttestationCAPortal/src/main/resources/application.properties'
COMP_JSON='../../../HIRS_AttestationCA/src/main/resources/component-class.json'
VENDOR_TABLE='../../../HIRS_Utils/src/main/resources/vendor-table.json'
ACA_MLDSA_SIZE=87
TLS_MLDSA_SIZE=87
DB_MLDSA_SIZE=87

help () {
  echo "  Syntax (short form): sh aca_setup.sh [-u|h|sp|sd|aa|ta|da|ams|tms|dms]"
  echo "  Syntax (long form): sh aca_setup.sh [--unattended|--help|--skip-db|--skip-pki|--aca-alg|--tls-alg|--db-alg|--aca-mldsa-size|--tls-mldsa-size|--db-mldsa-size]"
  echo "  Flag options:"
  echo "     [-u   | --unattended] Runs the script unattended"
  echo "     [-h   | --help] Prints this help message."
  echo "     [-sp  | --skip-pki] Skips the pki setup of the setup script."
  echo "     [-sd  | --skip-db] Skips the database setup of the setup script."
  echo "     [-aa  | --aca-alg] Sets the ACA's default algorithm (rsa, ecc, or mldsa) for Attestation Certificates"
  echo "     [-ta  | --tls-alg] Sets the ACA's default algorithm (rsa, ecc, or mldsa) for TLS on the ACA portal"
  echo "     [-da  | --db-alg] Sets the ACA's default algorithm (rsa, ecc, or mldsa) for use with MariaDB"
  echo "     [-ams | --aca-mldsa-size] Sets the ML-DSA parameter set (44, 65, or 87) for Attestation Certificates"
  echo "     [-tms | --tls-mldsa-size] Sets the ML-DSA parameter set (44, 65, or 87) for ACA portal TLS"
  echo "     [-dms | --db-mldsa-size] Sets the ML-DSA parameter set (44, 65, or 87) for MariaDB"
  echo
}

# Configure the PQ crypto policy on RHEL-based systems
configure_pq_crypto_policy() {
    # Only configure the policy if ML-DSA is selected for ACA, TLS, or DB
    if [[ "$ACA_ALG" != "mldsa" && "$TLS_ALG" != "mldsa" && "$DB_ALG" != "mldsa" ]]; then
        return 0
    fi

    # Skip non-RHEL-based systems
    local ID ID_LIKE
    source /etc/os-release
    if [[ "$ID" != "rhel" && "$ID" != "rocky" && " $ID_LIKE " != *" rhel "* ]]; then
        return 0
    fi

    # Determine the current crypto policy
    local current_policy
    current_policy=$(update-crypto-policies --show) || return 1
    if [[ ":${current_policy}:" == *":PQ:"* ]]; then
        return 0
    fi

    # Append the PQ subpolicy to the existing crypto policy
    echo "Updating crypto policy from ${current_policy} to ${current_policy}:PQ" | tee -a "$LOG_FILE"
    if ! update-crypto-policies --set "${current_policy}:PQ" >> "$LOG_FILE" 2>&1; then
        echo "ERROR: Failed to enable the PQ crypto subpolicy." | tee -a "$LOG_FILE"
        return 1
    fi
    echo "PQ crypto subpolicy successfully enabled." | tee -a "$LOG_FILE"
}

# Process parameters Argument handling
while [[ $# -gt 0 ]]; do
  case $1 in
    -sd|--skip-db)
      ARG_SKIP_DB=YES
      shift # past argument
      ;;
    -sp|--skip-pki)
      ARG_SKIP_PKI=YES
      shift # past argument
      ;;
    -u|--unattended)
      ARG_UNATTEND=YES
      shift # past argument
      ;;
   -aa|--aca-alg)
      ARG_ACA_ALG=YES
      shift # past argument
      ACA_ALG=$1
      shift # past parameter
      ;;
   -ta|--tls-alg)
      ARG_TLS_ALG=YES
      shift # past argument
      TLS_ALG=$1
      shift # past parameter
      ;;
   -da|--db-alg)
      ARG_DB_ALG=YES
      shift # past argument
      DB_ALG=$1
      shift # past parameter
      ;;
    -ams|--aca-mldsa-size)
      shift
      ACA_MLDSA_SIZE=$1
      shift
      ;;
    -tms|--tls-mldsa-size)
      shift
      TLS_MLDSA_SIZE=$1
      shift
      ;;
    -dms|--db-mldsa-size)
      shift
      DB_MLDSA_SIZE=$1
      shift
      ;;
    -h|--help)
      help
      exit 0
      shift # past argument
      ;;
    -*|--*)
      echo "aca_setup.sh: Unknown option $1"
      help
      exit 1
      ;;
    *)
     POSITIONAL_ARGS+=("$1") # save positional arg
     # shift # past argumfrom 'build/VERSION'ent
     break
      ;;
  esac
done

# Set default algorithms to rsa
if [ -z "$ARG_ACA_ALG" ]; then
     ACA_ALG="rsa"
     echo "Using default algorithm ($ACA_ALG) for Attestation Certs"
fi

if [ -z "$ARG_TLS_ALG" ]; then
     TLS_ALG="rsa"
     echo "Using default algorithm ($TLS_ALG) for the ACA portal"
fi

if [ -z "$ARG_DB_ALG" ]; then
     DB_ALG="rsa"
     echo "Using default algorithm ($DB_ALG) for the Database"
fi

# Check for valid algorithms
if [ ! "$ACA_ALG" == "rsa" ] && [ ! "$ACA_ALG" == "ecc" ] && [ ! "$ACA_ALG" == "mldsa" ]; then
   echo "Invalid ACA algorithm $ACA_ALG specified. Valid options are rsa, ecc, or mldsa."
   exit 1;
fi
if [ ! "$TLS_ALG" == "rsa" ] && [ ! "$TLS_ALG" == "ecc" ] && [ ! "$TLS_ALG" == "mldsa" ]; then
   echo "Invalid TLS algorithm $TLS_ALG specified. Valid options are rsa, ecc, or mldsa."
   exit 1;
fi
if [ ! "$DB_ALG" == "rsa" ] && [ ! "$DB_ALG" == "ecc" ] && [ ! "$DB_ALG" == "mldsa" ]; then
   echo "Invalid DB algorithm $DB_ALG specified. Valid options are rsa, ecc, or mldsa."
   exit 1;
fi

# Validate MLDSA size
validate_mldsa_size() {
  case "$1" in
    44|65|87)
      ;;
    *)
      echo "Invalid ML-DSA parameter set $1 specified. Valid options are 44, 65, or 87."
      exit 1
      ;;
  esac
}
validate_mldsa_size "$ACA_MLDSA_SIZE"
validate_mldsa_size "$TLS_MLDSA_SIZE"
validate_mldsa_size "$DB_MLDSA_SIZE"

#echo  "ARG_ACA_ALG is $ARG_ACA_ALG"
#echo  "ACA_ALG is $ACA_ALG"

#echo  "ARG_TLS_ALG is $ARG_TLS_ALG"
#echo "TLS_ALG is $TLS_ALG"

#echo "ARG_DB_ALG is  $ARG_DB_ALG"
#echo "DB_ALG is $DB_ALG"

#echo "Input is $1"
#if [[ $1 -eq 1 ]] ; then
#   echo "Install detected $1"
#   else
#   echo "Upgrade detected $1"
#fi

# Check for existing installation folders and exist if found
if [ -z "$ARG_UNATTEND" ]; then
  if [ -d "/etc/hirs" ]; then
    echo "/etc/hirs exists, aborting install."
    exit 1
  fi
  if [ -d "/opt/hirs" ]; then
    echo "/opt/hirs exists, aborting install."
    exit 1
  fi
fi

mkdir -p $HIRS_CONF_DIR $LOG_DIR $HIRS_JSON_DIR $ACA_OPT_DIR
touch "$LOG_FILE"

pushd "$SCRIPT_DIR" &>/dev/null || echo "Unable to push directory to stack"
# Check if build environment is being used and set up property files
if [ -f  $PROP_FILE ]; then
   cp -n $PROP_FILE $HIRS_CONF_DIR/
   cp -n $COMP_JSON $HIRS_JSON_DIR/
   cp -n $VENDOR_TABLE $HIRS_JSON_DIR/
fi

echo "ACA setup log file is $LOG_FILE"

if [ "$EUID" -ne 0 ]
      then echo "This script requires root.  Please run as root"
      exit 1
fi

echo "HIRS ACA Setup initiated on $(date +%Y-%m-%d)" >> "$LOG_FILE"

# Configure the crypto policy for ML-DSA database TLS.
configure_pq_crypto_policy || exit 1

# Create a version file for bootRun to use
if command -v git &> /dev/null; then
   git rev-parse --is-inside-work-tree  &> /dev/null;
   if [ $? -eq 0 ]; then
     jarVersion=$(cat '../../../VERSION').$(date +%s).$(git rev-parse --short  HEAD)
   echo "$jarVersion" > $ACA_VERSION_FILE
   fi
fi

# Set HIRS PKI  password
if [ -z "$HIRS_PKI_PWD" ]; then
   # Create a 32 character random password
   PKI_PASS=$(head -c 64 /dev/urandom | md5sum | tr -dc 'a-zA-Z0-9')
   echo "Using randomly generated password for the PKI key password" | tee -a "$LOG_FILE"
  else
   PKI_PASS=$HIRS_PKI_PWD
   echo "Using system supplied password for the PKI key password" | tee -a "$LOG_FILE"
fi

if [ -z "${ARG_SKIP_PKI}" ]; then
   ../pki/pki_setup.sh "$LOG_FILE" "$PKI_PASS" "$ARG_UNATTEND"
   if [ $? -eq 0 ]; then
        echo "ACA PKI  setup complete" | tee -a "$LOG_FILE"
      else
        echo "Error setting up ACA PKI" | tee -a "$LOG_FILE"
      exit 1
   fi
   else
      echo "ACA PKI setup not run due to command line argument: $ORIGINAL_ARGS" | tee -a "$LOG_FILE"
fi

if [ -z "${ARG_SKIP_DB}" ]; then
   ../db/db_create.sh "$LOG_FILE" "$PKI_PASS" "$DB_ALG" "$DB_MLDSA_SIZE" "$ARG_UNATTEND"
   if [ $? -eq 0 ]; then
      echo "ACA database setup complete" | tee -a "$LOG_FILE"
    else
      echo "Error setting up ACA DB" | tee -a "$LOG_FILE"
    exit 1
   fi
   else
      echo "ACA Database setup not run due to command line argument: $ORIGINAL_ARGS" | tee -a "$LOG_FILE"
fi

# Update properties file based upon algorithm choices
echo "Setting public key algorithm for TLS and ACA..."

# remove default config file lines for tomcat ssl aliases
  sed -i '/server.ssl.trust-alias/d' $SPRING_PROP_FILE
  sed -i '/server.ssl.key-alias/d' $SPRING_PROP_FILE

if [ "$TLS_ALG" == "rsa" ]; then
  echo "server.ssl.trust-alias=hirs_aca_tls_rsa_3k_sha384" >> $SPRING_PROP_FILE
  echo "server.ssl.key-alias=hirs_aca_tls_rsa_3k_sha384_key" >> $SPRING_PROP_FILE
elif [ "$TLS_ALG" == "ecc" ]; then
  echo "server.ssl.trust-alias=hirs_aca_tls_ecc_512_sha384" >> $SPRING_PROP_FILE
  echo "server.ssl.key-alias=hirs_aca_tls_ecc_512_sha384_key" >> $SPRING_PROP_FILE
elif [ "$TLS_ALG" == "mldsa" ]; then
  echo "server.ssl.trust-alias=hirs_aca_tls_mldsa_${TLS_MLDSA_SIZE}" >> $SPRING_PROP_FILE
  echo "server.ssl.key-alias=hirs_aca_tls_mldsa_${TLS_MLDSA_SIZE}_key" >> $SPRING_PROP_FILE
fi

 # remove default config file lines for aca aliases
  sed -i '/aca.certificates.leaf-three-key-alias/d' $SPRING_PROP_FILE
  sed -i '/aca.certificates.intermediate-key-alias/d' $SPRING_PROP_FILE
  sed -i '/aca.certificates.root-key-alias/d' $SPRING_PROP_FILE

if [ "$ACA_ALG" == "rsa" ]; then
  # Add new lines for aca aliases for the RSA public key algorithm
  {
  echo "aca.certificates.leaf-three-key-alias=HIRS_leaf_ca3_rsa_3k_sha384_key"
  echo "aca.certificates.intermediate-key-alias=HIRS_intermediate_ca_rsa_3k_sha384_key"
  echo "aca.certificates.root-key-alias=HIRS_root_ca_rsa_3k_sha384_key"
   } >> $SPRING_PROP_FILE
elif [ "$ACA_ALG" == "ecc" ]; then
  {
    # Add new lines for aca aliases for the ECC public key algorithm
  echo "aca.certificates.leaf-three-key-alias=HIRS_leaf_ca3_ecc_512_sha384_key"
  echo "aca.certificates.intermediate-key-alias=HIRS_intermediate_ca_ecc_512_sha384_key"
  echo "aca.certificates.root-key-alias=HIRS_root_ca_ecc_512_sha384_key"
  } >> $SPRING_PROP_FILE
elif [ "$ACA_ALG" == "mldsa" ]; then
  {
  echo "aca.certificates.leaf-three-key-alias=HIRS_leaf_ca3_mldsa_${ACA_MLDSA_SIZE}_key"
  echo "aca.certificates.intermediate-key-alias=HIRS_intermediate_ca_mldsa_${ACA_MLDSA_SIZE}_key"
  echo "aca.certificates.root-key-alias=HIRS_root_ca_mldsa_${ACA_MLDSA_SIZE}_key"
  } >> $SPRING_PROP_FILE
fi

echo "ACA setup complete" | tee -a "$LOG_FILE"

popd &>/dev/null || echo "Unable to pop directory from the stack"
