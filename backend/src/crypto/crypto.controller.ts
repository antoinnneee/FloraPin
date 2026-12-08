import {
  Body,
  Controller,
  Get,
  HttpCode,
  HttpStatus,
  Patch,
  Post,
  Put,
  UseGuards,
} from '@nestjs/common';
import { ApiBearerAuth, ApiTags } from '@nestjs/swagger';
import { CurrentUser } from '../auth/current-user.decorator';
import { JwtAuthGuard } from '../auth/jwt-auth.guard';
import { AuthenticatedUser } from '../auth/jwt.strategy';
import { CryptoService } from './crypto.service';
import {
  LookupPublicKeysDto,
  UpdateVaultPasswordDto,
  UpsertFlowerKeysDto,
  UpsertVaultDto,
} from './dto/crypto.dto';

@ApiTags('crypto')
@ApiBearerAuth('access-token')
@Controller('crypto')
@UseGuards(JwtAuthGuard)
export class CryptoController {
  constructor(private readonly crypto: CryptoService) {}

  @Get('vault')
  getVault(@CurrentUser() user: AuthenticatedUser) {
    return this.crypto.getVault(user.userId);
  }

  @Put('vault')
  upsertVault(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: UpsertVaultDto,
  ) {
    return this.crypto.upsertVault(user.userId, dto);
  }

  @Patch('vault/password')
  updateVaultPassword(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: UpdateVaultPasswordDto,
  ) {
    return this.crypto.updateVaultPassword(user.userId, dto);
  }

  @Post('public-keys')
  @HttpCode(HttpStatus.OK)
  async lookupPublicKeys(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: LookupPublicKeysDto,
  ) {
    return {
      keys: await this.crypto.lookupPublicKeys(user.userId, dto.userIds),
    };
  }

  @Post('flower-keys')
  @HttpCode(HttpStatus.OK)
  upsertFlowerKeys(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: UpsertFlowerKeysDto,
  ) {
    return this.crypto.upsertFlowerKeys(user.userId, dto.grants);
  }

  @Get('pending-key-grants')
  pendingKeyGrants(@CurrentUser() user: AuthenticatedUser) {
    return this.crypto.pendingKeyGrants(user.userId);
  }
}
