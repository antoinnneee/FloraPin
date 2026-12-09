import { Controller, Get, Module, Req } from '@nestjs/common';
import { APP_GUARD, NestFactory } from '@nestjs/core';
import type { NestExpressApplication } from '@nestjs/platform-express';
import { ThrottlerGuard, ThrottlerModule } from '@nestjs/throttler';
import type { Request } from 'express';
import request from 'supertest';
import { configureTrustProxy } from './trust-proxy';

@Controller()
class TestController {
  @Get()
  clientIp(@Req() req: Request): { ip: string | undefined } {
    return { ip: req.ip };
  }
}

@Module({
  imports: [ThrottlerModule.forRoot([{ limit: 2, ttl: 60_000 }])],
  controllers: [TestController],
  providers: [{ provide: APP_GUARD, useClass: ThrottlerGuard }],
})
class TestModule {}

describe('Client IP behind Caddy', () => {
  let app: NestExpressApplication;

  beforeEach(async () => {
    app = await NestFactory.create<NestExpressApplication>(TestModule, {
      logger: false,
    });
    await app.init();
  });

  afterEach(async () => {
    await app.close();
  });

  it('uses the trusted proxy’s client address for separate quotas', async () => {
    configureTrustProxy(app, '127.0.0.1');
    const api = request(app.getHttpServer());

    for (let attempt = 0; attempt < 2; attempt++) {
      await api.get('/').set('X-Forwarded-For', '192.0.2.10').expect(200, {
        ip: '192.0.2.10',
      });
    }
    await api.get('/').set('X-Forwarded-For', '192.0.2.10').expect(429);
    await api.get('/').set('X-Forwarded-For', '2001:db8::10').expect(200, {
      ip: '2001:db8::10',
    });
  });

  it.each([undefined, '172.30.89.2'])(
    'ignores forwarded addresses from a direct client (trusted peer: %s)',
    async (trustedProxyIp) => {
      configureTrustProxy(app, trustedProxyIp);
      const api = request(app.getHttpServer());
      const baseline = await api.get('/').expect(200);
      await api.get('/').set('X-Forwarded-For', '192.0.2.10').expect(200, baseline.body);
      await api.get('/').set('X-Forwarded-For', '192.0.2.11').expect(429);
    },
  );

  it.each(['true', '1', '172.30.89.0/29'])('rejects broad trust: %s', (value) => {
    expect(() => configureTrustProxy(app, value)).toThrow('TRUSTED_PROXY_IP');
  });
});
