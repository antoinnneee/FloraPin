#!/bin/bash
set -euo pipefail

domain=florapin.pattounecorp.ovh
acme_email=${ACME_EMAIL:-pattounecorp@gmail.com}
state_dir=/var/lib/florapin-tls
certificate="$state_dir/certificates/$domain.crt"

/usr/bin/lego --server https://acme-v02.api.letsencrypt.org/directory \
    --path "$state_dir" --email "$acme_email" --accept-tos \
    --domains "$domain" --tls --tls.port 127.0.0.1:19443 renew --days 30

# Retry a failed reload on the next run even if lego already renewed the file.
expected=$(/usr/bin/openssl x509 -in "$certificate" -noout -fingerprint -sha256)
served=$(
    # Passer par le routeur SNI qui envoie l’en-tête PROXY au vhost TLS.
    /usr/bin/timeout 8s /usr/bin/openssl s_client -connect 127.0.0.1:443 \
        -servername "$domain" </dev/null 2>/dev/null |
        /usr/bin/openssl x509 -noout -fingerprint -sha256 2>/dev/null
) || served=

if [[ "$expected" != "$served" ]]; then
    /usr/sbin/nginx -t
    /usr/bin/systemctl reload nginx
fi
