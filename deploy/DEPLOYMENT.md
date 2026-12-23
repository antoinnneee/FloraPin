# Modifications de déploiement — mise en ligne de FloraPin

Récapitulatif des changements effectués pour installer et exposer FloraPin sur le
VPS (`florapin.pattounecorp.ovh`). Deux catégories :

- **A. Fichiers du dépôt** (versionnés ici).
- **B. Configuration de l'hôte** (hors dépôt — nginx / systemd / lego, à
  reproduire manuellement sur un nouveau serveur).

Contexte serveur : Docker est installé **via snap** (service systemd
`snap.docker.dockerd.service`, pas `docker.service`). Le **port 80 public n'atteint
pas ce serveur**. Let's Encrypt valide le domaine par TLS-ALPN-01 sur le port 443.

---

## A. Fichiers du dépôt

### 1. `deploy/install-service.sh` — détection auto du service Docker
Le script référençait en dur `docker.service` dans l'unité systemd générée, ce qui
échouait sur cette machine (Docker = snap). Détection automatique :

```bash
DOCKER_SVC=""
for _svc in docker.service snap.docker.dockerd.service; do
    if systemctl cat "$_svc" &>/dev/null; then DOCKER_SVC="$_svc"; break; fi
done
DOCKER_SVC="${DOCKER_SVC:-docker.service}"
```

Et l'unité systemd utilise `$DOCKER_SVC` :
```ini
Requires=$DOCKER_SVC
After=$DOCKER_SVC network-online.target
```

### 2. `deploy/Caddyfile` — Caddy en HTTP simple (le TLS est géré par nginx)
Avant : `{$DOMAIN} { … }` → Caddy faisait l'auto-HTTPS (Let's Encrypt) et
redirigeait tout en 308 vers HTTPS, ce qui cassait l'accès puisque le TLS public est
assuré par le nginx de l'hôte. Caddy écoute en clair sur `:80` et son port est
publié sur `127.0.0.1:8088`. Il fait confiance aux en-têtes de la passerelle du
réseau Docker `edge` (`172.30.89.1`) par laquelle arrive nginx.

```caddyfile
{
    servers {
        trusted_proxies static {$NGINX_PROXY_IP}
        trusted_proxies_strict
    }
}
:80 {
    encode gzip
    handle /api/* {
        reverse_proxy api:{$API_PORT:3000} {
            header_up X-Forwarded-For {client_ip}
        }
    }
    handle {
        root * /srv/landing
        file_server
        try_files {path} {path}/ /index.html
    }
}
```

### 3. `deploy/docker-compose.yml` — suppression de la publication du port 443
Caddy ne fait plus de HTTPS : la publication `443` devenait un port mort. Service
`proxy`, section `ports` :

```yaml
    ports:
      - "127.0.0.1:${HTTP_PORT:-80}:80"
```

L’API fait confiance à l’adresse de Caddy (`172.30.89.2`) sur le réseau `edge`.
Pour un lancement direct de l’API, laisser `TRUSTED_PROXY_IP` vide. Vérifier
que `172.30.89.0/29` est libre avant de créer le réseau. Si le sous-réseau est
déjà utilisé, modifier ensemble les adresses du réseau, de la passerelle et
de Caddy dans Compose, ainsi que `NGINX_PROXY_IP` et `TRUSTED_PROXY_IP`.

### 4. `deploy/nginx-florapin.conf`
Le vhost TLS sur `127.0.0.1:9443` accepte PROXY protocol du routeur local.
Il remplace `X-Forwarded-For` par l’adresse source restaurée avant de transmettre
la requête à Caddy. Installer le vhost et `nginx-florapin-stream.conf` ensemble
(voir section B).

### 5. `deploy/nginx-florapin-http.conf`
Variante historique du vhost pour la validation HTTP en webroot, conservée pour
référence.

### 6. `landing/astro.config.mjs`
`site` corrigé vers `https://florapin.pattounecorp.ovh` (URLs canoniques / Open
Graph). Rebuild de la vitrine requis au déploiement.

---

## B. Configuration de l'hôte (hors dépôt — à reproduire manuellement)

> Toutes ces commandes nécessitent `sudo` et un terminal interactif.

### 1. Service systemd `florapin`
Installé une fois via le script :
```bash
cd ~/floraPin/deploy && ./install-service.sh
```
Pilotage : `sudo systemctl {start,stop,restart} florapin`.

### 2. DNS (OVH)
Enregistrement **A** : `florapin.pattounecorp.ovh` → `78.122.112.36`.

### 3. Certificat TLS — validation sur le port 443

Dans le bloc `stream {}` de `/etc/nginx/nginx.conf`, ajouter cette table avant
la table de routage SNI existante.

```nginx
map $ssl_preread_alpn_protocols $florapin_tls_backend {
    acme-tls/1 127.0.0.1:19443;
    default    127.0.0.1:9443;
}
```

Dans la table SNI existante, ajouter ou mettre à jour l'entrée FloraPin.

```nginx
florapin.pattounecorp.ovh $florapin_tls_backend;
```

Inclure ensuite le fichier du relais dans `stream {}`, après les tables. Sur
le serveur historique, la table SNI fournit `$mdc_backend`. Adapter ce nom dans
les deux fichiers si la table a un autre nom.

```nginx
include /etc/nginx/stream-florapin.conf;
```

Dans le serveur `stream` public sur `:443`, conserver `ssl_preread on;`, ajouter
`proxy_protocol on;` et remplacer `proxy_pass` par ce qui suit.

```nginx
proxy_pass $florapin_stream_target;
```

Le vhost FloraPin reçoit l’en-tête PROXY directement. Le relais `127.0.0.1:19444`
retire cet en-tête pour les autres sites et pour les connexions `acme-tls/1`
dirigées vers lego sur `127.0.0.1:19443`. Le port public accepte toujours les
connexions TLS ordinaires.

### 4. Vhost nginx et renouvellement automatique

Pour un compte lego existant, vérifier l’adresse enregistrée avant de remplacer
le script de renouvellement. Si elle diffère de `pattounecorp@gmail.com`,
définir `ACME_EMAIL` dans le service systemd avec l’adresse du compte existant
jusqu’à sa migration. Le changement de contact dans FloraPin ne migre pas ce compte.

```bash
sudo install -m 0644 ~/floraPin/deploy/nginx-florapin-stream.conf /etc/nginx/stream-florapin.conf
sudo cp ~/floraPin/deploy/nginx-florapin.conf /etc/nginx/sites-available/florapin
sudo ln -sfn /etc/nginx/sites-available/florapin /etc/nginx/sites-enabled/florapin
sudo nginx -t && sudo systemctl reload nginx

cd ~/floraPin/deploy
sudo install -m 0755 florapin-tls-renew.sh /usr/local/sbin/florapin-tls-renew
sudo install -m 0644 florapin-tls-renew.service florapin-tls-renew.timer /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl start florapin-tls-renew.service
sudo systemctl enable --now florapin-tls-renew.timer
```

Sur une installation neuve, installer lego et obtenir le premier certificat
avant d’activer le vhost final. Charger provisoirement le routage SNI avec la
table ALPN ci-dessus et le vhost HTTP de l’étape A.5. Garder `proxy_pass
$mdc_backend;` dans le routeur et activer PROXY protocol uniquement après
l’émission du certificat.

```bash
sudo apt-get install --no-install-recommends lego
sudo install -d -m 0700 /var/lib/florapin-tls
sudo lego --server https://acme-v02.api.letsencrypt.org/directory \
    --path /var/lib/florapin-tls --email pattounecorp@gmail.com \
    --accept-tos --domains florapin.pattounecorp.ovh \
    --tls --tls.port 127.0.0.1:19443 run
```

Le timer lance une vérification chaque jour. Lego renouvelle le certificat à
partir de 30 jours avant son échéance et conserve le compte ACME, la chaîne
et la clé dans `/var/lib/florapin-tls`. Sur le serveur historique, l'ancienne
configuration de renouvellement Certbot de FloraPin est archivée sous
`/var/backups/`.

### 5. Vérification
```bash
curl -sSI https://florapin.pattounecorp.ovh/  # HTTP 200
curl -sS https://florapin.pattounecorp.ovh/api/v1/users/me -o /dev/null -w '%{http_code}\n'  # HTTP 401 sans jeton
systemctl list-timers florapin-tls-renew.timer
sudo journalctl -u florapin-tls-renew.service
```

Pour vérifier le quota, effectuer quelques requêtes sans effet de bord depuis
deux adresses source distinctes. Sur `GET /api/v1/health` (ou un endpoint
public équivalent), comparer les en-têtes
`X-RateLimit-Remaining`. Une requête répétée depuis la même adresse avec un
`X-Forwarded-For` arbitraire doit débiter le même compteur. Comparer les sources
au journal `/var/log/nginx/florapin_access.log` et vérifier que `8088` écoute
uniquement sur `127.0.0.1`.

---

## Schéma du flux public

```
Internet :443
   └─▶ nginx stream{} (SNI router, /etc/nginx/nginx.conf)
         └─ SNI = florapin.pattounecorp.ovh
               ├─ ALPN acme-tls/1 ─▶ relais 127.0.0.1:19444 ─▶ lego sur 127.0.0.1:19443
               └─ TLS + PROXY ─▶ vhost nginx sur 127.0.0.1:9443
                     └─ Caddy sur 127.0.0.1:8088 ─▶ vitrine (/srv/landing) + API (/api/* → NestJS:3000)
```
