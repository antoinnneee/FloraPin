import { Controller, Get, Header, Param } from '@nestjs/common';
import { ApiOperation, ApiTags } from '@nestjs/swagger';
import { Throttle } from '@nestjs/throttler';
import { AppReleaseView, AppVersionService } from './app-version.service';

/**
 * Endpoint public de vérification de mise à jour (remplace Google Play
 * In-App Updates). Ne reçoit aucune donnée personnelle ni identifiant d'appareil.
 */
@ApiTags('app-version')
@Controller('app-version')
export class AppVersionController {
  constructor(private readonly appVersion: AppVersionService) {}

  @Get(':platform')
  @Throttle({ default: { limit: 30, ttl: 60_000 } })
  @Header('Cache-Control', 'public, max-age=300')
  @ApiOperation({
    summary: 'Dernière version publiée de l’application (android ou desktop)',
  })
  getRelease(@Param('platform') platform: string): Promise<AppReleaseView> {
    return this.appVersion.getRelease(this.appVersion.parsePlatform(platform));
  }
}
