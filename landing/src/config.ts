import versionInfo from './version.json';

// deploy.sh génère version.json sur le VPS à partir du tag de la piste Play.
export const APP_VERSION = versionInfo.version;
export const SUPPORT_EMAIL = 'pattounecorp@gmail.com';

export const PLAY_STORE_URL =
  'https://play.google.com/store/apps/details?id=com.florapin.app';
export const ANDROID_REQUIREMENT = 'Android 8 ou version ultérieure';

/** Remettre à false uniquement quand la fiche publique est accessible. */
export const CLOSED_BETA = true;
export const PLAY_TEST_GROUP_URL = 'https://groups.google.com/g/florapin-testeurs';
export const PLAY_TEST_OPT_IN_URL = 'https://play.google.com/apps/testing/com.florapin.app';
