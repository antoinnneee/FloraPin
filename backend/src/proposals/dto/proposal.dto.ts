import {
  IsIn,
  IsInt,
  IsOptional,
  IsString,
  MaxLength,
  MinLength,
} from 'class-validator';

export class ProposeSpeciesDto {
  @IsOptional()
  @IsString()
  @MinLength(2)
  @MaxLength(200)
  species?: string;

  @IsOptional()
  @IsInt()
  @IsIn([0, 1])
  encryptionVersion?: number;

  @IsOptional()
  @IsString()
  @MaxLength(2048)
  encryptedSpecies?: string;
}

export class AcceptProposalDto {
  @IsOptional()
  @IsString()
  @MaxLength(32768)
  encryptedPayload?: string;
}
