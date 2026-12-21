import { Module } from '@nestjs/common';
import { RetentionCleanupService } from './retention-cleanup.service';

@Module({
  providers: [RetentionCleanupService],
})
export class RetentionCleanupModule {}
