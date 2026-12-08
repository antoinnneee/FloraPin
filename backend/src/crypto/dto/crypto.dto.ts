import { Type } from 'class-transformer';
import {
  ArrayMaxSize,
  IsArray,
  IsBoolean,
  IsInt,
  IsOptional,
  IsString,
  IsUUID,
  Max,
  MaxLength,
  Min,
  MinLength,
  ValidateNested,
} from 'class-validator';

export class UpsertVaultDto {
  @IsOptional()
  @IsInt()
  @Min(1)
  @Max(10)
  keyVersion?: number;

  @IsString()
  @MinLength(16)
  @MaxLength(2048)
  publicKey!: string;

  @IsString()
  @MinLength(16)
  @MaxLength(4096)
  encryptedPrivateKeyByPassword!: string;

  @IsString()
  @MinLength(8)
  @MaxLength(256)
  passwordSalt!: string;

  @IsInt()
  @Min(100_000)
  @Max(2_000_000)
  passwordKdfIterations!: number;

  @IsString()
  @MinLength(16)
  @MaxLength(4096)
  encryptedPrivateKeyByRecovery!: string;

  @IsString()
  @MinLength(8)
  @MaxLength(256)
  recoverySalt!: string;

  @IsInt()
  @Min(100_000)
  @Max(2_000_000)
  recoveryKdfIterations!: number;

  /** Requis uniquement pour réinitialiser un coffre existant (perte clé de récupération). */
  @IsOptional()
  @IsBoolean()
  force?: boolean;
}

export class UpdateVaultPasswordDto {
  @IsString()
  @MinLength(16)
  @MaxLength(4096)
  encryptedPrivateKeyByPassword!: string;

  @IsString()
  @MinLength(8)
  @MaxLength(256)
  passwordSalt!: string;

  @IsInt()
  @Min(100_000)
  @Max(2_000_000)
  passwordKdfIterations!: number;
}

export class LookupPublicKeysDto {
  @IsArray()
  @ArrayMaxSize(200)
  @IsUUID('4', { each: true })
  userIds!: string[];
}

export class FlowerKeyGrantDto {
  @IsUUID()
  flowerId!: string;

  @IsUUID()
  recipientUserId!: string;

  @IsString()
  @MinLength(16)
  @MaxLength(1024)
  wrappedContentKey!: string;

  @IsOptional()
  @IsString()
  @MinLength(16)
  @MaxLength(1024)
  wrappedGpsKey?: string | null;

  @IsOptional()
  @IsInt()
  @Min(1)
  @Max(10)
  keyVersion?: number;
}

export class UpsertFlowerKeysDto {
  @IsArray()
  @ArrayMaxSize(500)
  @ValidateNested({ each: true })
  @Type(() => FlowerKeyGrantDto)
  grants!: FlowerKeyGrantDto[];
}
