import {
  IsInt,
  IsOptional,
  IsString,
  Matches,
  Max,
  MaxLength,
  Min,
} from 'class-validator';

export class UpdateAppReleaseDto {
  @IsInt()
  @Min(1)
  @Max(1_000_000_000)
  latestVersionCode!: number;

  @IsString()
  @MaxLength(32)
  @Matches(/^[0-9A-Za-z][0-9A-Za-z._+-]{0,31}$/, {
    message: 'latestVersionName doit être un numéro de version valide (ex. 1.25.4).',
  })
  latestVersionName!: string;

  @IsOptional()
  @IsInt()
  @Min(1)
  @Max(1_000_000_000)
  minVersionCode?: number;

  @IsOptional()
  @IsString()
  @MaxLength(1000)
  releaseNotes?: string;

  @IsOptional()
  @IsString()
  @MaxLength(500)
  storeUrl?: string;
}
