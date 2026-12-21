import {
  ArrayMaxSize,
  IsArray,
  IsBoolean,
  IsIn,
  IsInt,
  IsISO8601,
  IsLatitude,
  IsLongitude,
  IsNumber,
  IsOptional,
  IsString,
  IsUUID,
  Max,
  MaxLength,
  Min,
} from 'class-validator';
import { FlowerVisibility } from '../flower.entity';

const VISIBILITIES: FlowerVisibility[] = ['private', 'friends'];

export class CreateFlowerDto {
  @IsISO8601()
  takenAt: string;

  @IsOptional()
  @IsLatitude()
  latitude?: number;

  @IsOptional()
  @IsLongitude()
  longitude?: number;

  @IsOptional()
  @IsNumber()
  @Min(0)
  @Max(100000)
  accuracyM?: number;

  @IsOptional()
  @IsString()
  @MaxLength(2000)
  notes?: string;

  @IsOptional()
  @IsIn(VISIBILITIES)
  visibility?: FlowerVisibility;

  /** Diffusion du GPS au feed des amis (NODE-136), défaut true. */
  @IsOptional()
  @IsBoolean()
  feedIncludeGps?: boolean;

  @IsOptional()
  @IsString()
  @MaxLength(200)
  species?: string;

  @IsOptional()
  @IsArray()
  @ArrayMaxSize(20)
  @IsString({ each: true })
  @MaxLength(60, { each: true })
  tags?: string[];

  @IsOptional()
  @IsInt()
  @IsIn([0, 1])
  encryptionVersion?: number;

  @IsOptional()
  @IsString()
  @MaxLength(32768)
  encryptedPayload?: string;

  @IsOptional()
  @IsString()
  @MaxLength(2048)
  encryptedGps?: string | null;

  @IsOptional()
  @IsString()
  @MaxLength(1024)
  wrappedContentKey?: string;

  @IsOptional()
  @IsString()
  @MaxLength(1024)
  wrappedGpsKey?: string | null;
}

export class UpdateFlowerDto {
  @IsOptional()
  @IsString()
  @MaxLength(2000)
  notes?: string;

  @IsOptional()
  @IsIn(VISIBILITIES)
  visibility?: FlowerVisibility;

  /** Diffusion du GPS au feed des amis (NODE-136). */
  @IsOptional()
  @IsBoolean()
  feedIncludeGps?: boolean;

  @IsOptional()
  @IsISO8601()
  takenAt?: string;

  @IsOptional()
  @IsLatitude()
  latitude?: number;

  @IsOptional()
  @IsLongitude()
  longitude?: number;

  @IsOptional()
  @IsNumber()
  @Min(0)
  @Max(100000)
  accuracyM?: number;

  /** Efface explicitement la position GPS (compatible clients omettant les null). */
  @IsOptional()
  @IsBoolean()
  clearGps?: boolean;

  @IsOptional()
  @IsString()
  @MaxLength(200)
  species?: string;

  /** Rattachement au référentiel d'espèces (NODE-128). */
  @IsOptional()
  @IsUUID()
  speciesId?: string;

  @IsOptional()
  @IsArray()
  @ArrayMaxSize(20)
  @IsString({ each: true })
  @MaxLength(60, { each: true })
  tags?: string[];

  @IsOptional()
  @IsInt()
  @IsIn([0, 1])
  encryptionVersion?: number;

  @IsOptional()
  @IsString()
  @MaxLength(32768)
  encryptedPayload?: string;

  @IsOptional()
  @IsString()
  @MaxLength(2048)
  encryptedGps?: string | null;

  @IsOptional()
  @IsString()
  @MaxLength(1024)
  wrappedContentKey?: string;

  @IsOptional()
  @IsString()
  @MaxLength(1024)
  wrappedGpsKey?: string | null;
}

/** Filtres de recherche des fleurs (par espèce / étiquette). */
export class SearchFlowersQueryDto {
  @IsOptional()
  @IsString()
  @MaxLength(200)
  species?: string;

  @IsOptional()
  @IsString()
  @MaxLength(60)
  tag?: string;
}
