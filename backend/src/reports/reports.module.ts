import { Module } from '@nestjs/common';
import { TypeOrmModule } from '@nestjs/typeorm';
import { FlowerComment } from '../comments/flower-comment.entity';
import { Flower } from '../flowers/flower.entity';
import { FriendshipsModule } from '../friendships/friendships.module';
import { SharesModule } from '../shares/shares.module';
import { UsersModule } from '../users/users.module';
import { AbuseReport } from './abuse-report.entity';
import { ReportsController } from './reports.controller';
import { ReportsService } from './reports.service';

@Module({
  imports: [
    TypeOrmModule.forFeature([AbuseReport, Flower, FlowerComment]),
    SharesModule,
    FriendshipsModule,
    UsersModule,
  ],
  controllers: [ReportsController],
  providers: [ReportsService],
  exports: [ReportsService],
})
export class ReportsModule {}
