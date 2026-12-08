import {
  IsBoolean,
  IsIn,
  IsOptional,
  IsString,
  IsUUID,
  MaxLength,
} from 'class-validator';
import { ReportReason, ReportTargetType } from '../abuse-report.entity';

const TARGET_TYPES: ReportTargetType[] = ['flower', 'comment', 'user'];
const REASONS: ReportReason[] = [
  'inappropriate',
  'harassment',
  'spam',
  'illegal',
  'other',
];

export class CreateReportDto {
  @IsIn(TARGET_TYPES)
  targetType!: ReportTargetType;

  @IsOptional()
  @IsUUID()
  targetUserId?: string;

  @IsOptional()
  @IsUUID()
  flowerId?: string;

  @IsOptional()
  @IsUUID()
  commentId?: string;

  @IsIn(REASONS)
  reason!: ReportReason;

  @IsOptional()
  @IsString()
  @MaxLength(1000)
  details?: string;

  /**
   * Divulgation volontaire de la clé AES-256 (Base64, 32 octets) de la fleur
   * signalée uniquement, afin que la modération vérifie le contenu chiffré.
   */
  @IsOptional()
  @IsString()
  @MaxLength(128)
  disclosedContentKey?: string;

  @IsOptional()
  @IsBoolean()
  alsoBlock?: boolean;
}
