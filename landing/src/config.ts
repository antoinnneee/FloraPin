import versionInfo from './version.json';

// Version réelle de l'app (`versionName` de app/build.gradle.kts). version.json
// est régénéré par deploy.sh depuis build.gradle.kts à chaque déploiement (là où
// le dossier app/ est disponible) : la vitrine annonce ainsi la version
// effectivement distribuée, sans dépendre de app/ au build (absent du VPS).
export const APP_VERSION = versionInfo.version;

export const PLAY_STORE_URL =
  'https://play.google.com/store/apps/details?id=com.florapin.app';
export const ANDROID_REQUIREMENT = 'Android 8 ou version ultérieure';
