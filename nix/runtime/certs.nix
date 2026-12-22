# The CA certificates with the file names of Android: the hash of the subject and a number.
# Conscrypt accepts no text before the certificate, so openssl writes only the PEM block.
{ host, ... }:
host.runCommand "android-cacerts" { nativeBuildInputs = [ host.openssl ]; } ''
  mkdir $out
  for cert in ${host.cacert.unbundled}/etc/ssl/certs/*.crt; do
    hash=$(openssl x509 -subject_hash_old -noout -in $cert)
    n=0
    while [ -e $out/$hash.$n ]; do n=$((n + 1)); done
    openssl x509 -in $cert -out $out/$hash.$n
  done
''
