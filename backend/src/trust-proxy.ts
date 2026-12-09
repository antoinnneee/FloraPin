import type { NestExpressApplication } from '@nestjs/platform-express';
import { isIP } from 'node:net';

export function configureTrustProxy(
  app: NestExpressApplication,
  trustedProxyIp?: string,
): void {
  if (trustedProxyIp && !isIP(trustedProxyIp)) {
    throw new Error('TRUSTED_PROXY_IP must be a single IPv4 or IPv6 address');
  }

  app.set('trust proxy', trustedProxyIp || false);
}
