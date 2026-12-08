import { IsEmail, IsInt, IsOptional, Max, Min } from 'class-validator';

export class ManualPasswordResetDto {
  @IsEmail()
  email!: string;

  @IsOptional()
  @IsInt()
  @Min(1)
  @Max(168)
  ttlHours?: number;
}
