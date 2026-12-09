import {
  Body,
  Controller,
  DefaultValuePipe,
  Get,
  Header,
  Param,
  ParseIntPipe,
  ParseUUIDPipe,
  Post,
  Put,
  Query,
  Res,
  UseGuards,
} from '@nestjs/common';
import { ApiExcludeController } from '@nestjs/swagger';
import { Throttle } from '@nestjs/throttler';
import type { Response } from 'express';
import { AppVersionService } from '../app-version/app-version.service';
import { UpdateAppReleaseDto } from '../app-version/dto/update-app-release.dto';
import { AuthService } from '../auth/auth.service';
import { AdminGuard } from './admin.guard';
import { AdminService } from './admin.service';
import { adminDashboardHtml } from './dashboard.html';
import { ManualPasswordResetDto } from './dto/manual-password-reset.dto';
import { ResolveReportDto } from './dto/resolve-report.dto';

@ApiExcludeController()
@Throttle({ default: { limit: 30, ttl: 60_000 } })
@Controller('admin')
export class AdminController {
  constructor(
    private readonly admin: AdminService,
    private readonly auth: AuthService,
    private readonly appVersion: AppVersionService,
  ) {}

  /** Coquille sans données sensibles ; les appels JSON sont protégés par AdminGuard. */
  @Get('dashboard')
  @Header('Content-Type', 'text/html; charset=utf-8')
  dashboard(): string {
    return adminDashboardHtml();
  }

  @Get('overview')
  @UseGuards(AdminGuard)
  @Header('Cache-Control', 'no-store')
  overview() {
    return this.admin.overview();
  }

  @Post('password-resets')
  @UseGuards(AdminGuard)
  @Throttle({ default: { limit: 10, ttl: 60_000 } })
  @Header('Cache-Control', 'no-store')
  createPasswordReset(@Body() dto: ManualPasswordResetDto) {
    return this.auth.createManualPasswordReset(dto.email, dto.ttlHours ?? 48);
  }

  @Get('reports')
  @UseGuards(AdminGuard)
  @Header('Cache-Control', 'no-store')
  reports(
    @Query('status', new DefaultValuePipe('open')) status: string,
    @Query('page', new DefaultValuePipe(1), ParseIntPipe) page: number,
    @Query('pageSize', new DefaultValuePipe(20), ParseIntPipe) pageSize: number,
  ) {
    return this.admin.reports(status, page, pageSize);
  }

  @Get('reports/:id/media')
  @UseGuards(AdminGuard)
  @Header('Cache-Control', 'no-store')
  async reportMedia(
    @Param('id', ParseUUIDPipe) id: string,
    @Res() res: Response,
  ): Promise<void> {
    const { buffer, contentType } = await this.admin.reportMedia(id);
    res.setHeader('Content-Type', contentType);
    res.setHeader('Cache-Control', 'no-store');
    res.send(buffer);
  }

  @Post('reports/:id/resolve')
  @UseGuards(AdminGuard)
  @Header('Cache-Control', 'no-store')
  resolveReport(
    @Param('id', ParseUUIDPipe) id: string,
    @Body() dto: ResolveReportDto,
  ) {
    return this.admin.resolveReport(id, dto.action, dto.note);
  }

  @Get('client-logs')
  @UseGuards(AdminGuard)
  @Header('Cache-Control', 'no-store')
  clientLogs(
    @Query('page', new DefaultValuePipe(1), ParseIntPipe) page: number,
    @Query('pageSize', new DefaultValuePipe(12), ParseIntPipe) pageSize: number,
  ) {
    return this.admin.clientLogs(page, pageSize);
  }

  @Get('app-version/:platform')
  @UseGuards(AdminGuard)
  @Header('Cache-Control', 'no-store')
  getAppVersion(@Param('platform') platform: string) {
    return this.appVersion.getRelease(this.appVersion.parsePlatform(platform));
  }

  @Put('app-version/:platform')
  @UseGuards(AdminGuard)
  @Header('Cache-Control', 'no-store')
  updateAppVersion(
    @Param('platform') platform: string,
    @Body() dto: UpdateAppReleaseDto,
  ) {
    return this.appVersion.upsertRelease(
      this.appVersion.parsePlatform(platform),
      dto,
    );
  }
}
