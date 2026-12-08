import { IsIn, IsOptional, IsString, MaxLength } from 'class-validator';

export type ResolveReportAction = 'dismiss' | 'delete_content' | 'suspend_user';

export class ResolveReportDto {
  @IsIn(['dismiss', 'delete_content', 'suspend_user'])
  action!: ResolveReportAction;

  @IsOptional()
  @IsString()
  @MaxLength(500)
  note?: string;
}
