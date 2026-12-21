import { Module } from '@nestjs/common';
import { ConfigModule, ConfigService } from '@nestjs/config';
import { APP_GUARD } from '@nestjs/core';
import { ThrottlerGuard, ThrottlerModule } from '@nestjs/throttler';
import { TypeOrmModule } from '@nestjs/typeorm';
import { AdminModule } from './admin/admin.module';
import { AlbumsModule } from './albums/albums.module';
import { AppVersionModule } from './app-version/app-version.module';
import { AuthModule } from './auth/auth.module';
import { BadgesModule } from './badges/badges.module';
import { ClientLogsModule } from './client-logs/client-logs.module';
import { CommentsModule } from './comments/comments.module';
import { CryptoModule } from './crypto/crypto.module';
import { FeedModule } from './feed/feed.module';
import { FlowersModule } from './flowers/flowers.module';
import { FriendProfileModule } from './friend-profile/friend-profile.module';
import { FriendshipsModule } from './friendships/friendships.module';
import { GroupsModule } from './groups/groups.module';
import { HealthModule } from './health/health.module';
import { IdentificationRequestsModule } from './identification-requests/identification-requests.module';
import { LikesModule } from './likes/likes.module';
import { MailModule } from './mail/mail.module';
import { NotificationsModule } from './notifications/notifications.module';
import { ObservabilityModule } from './observability/observability.module';
import { ProposalsModule } from './proposals/proposals.module';
import { PushModule } from './push/push.module';
import { ReportsModule } from './reports/reports.module';
import { RetentionCleanupModule } from './retention/retention-cleanup.module';
import { SharesModule } from './shares/shares.module';
import { SpeciesModule } from './species/species.module';
import { StorageCleanupModule } from './storage/storage-cleanup.module';
import { SyncModule } from './sync/sync.module';
import { UsersModule } from './users/users.module';

@Module({
  imports: [
    ConfigModule.forRoot({ isGlobal: true }),
    ThrottlerModule.forRoot({
      throttlers: [{ ttl: 60_000, limit: 100 }],
      skipIf: () => process.env.DISABLE_THROTTLE === 'true',
    }),
    ObservabilityModule,
    TypeOrmModule.forRootAsync({
      inject: [ConfigService],
      useFactory: (config: ConfigService) => ({
        type: 'postgres',
        host: config.get<string>('DATABASE_HOST', 'localhost'),
        port: config.get<number>('DATABASE_PORT', 5432),
        username: config.get<string>('DATABASE_USER', 'florapin'),
        password: config.get<string>('DATABASE_PASSWORD', ''),
        database: config.get<string>('DATABASE_NAME', 'florapin'),
        autoLoadEntities: true,
        synchronize: false,
        extra: {
          max: Number(config.get<string>('DATABASE_POOL_MAX', '20')),
        },
      }),
    }),
    MailModule,
    CryptoModule,
    AdminModule,
    AppVersionModule,
    AuthModule,
    UsersModule,
    FlowersModule,
    SpeciesModule,
    AlbumsModule,
    GroupsModule,
    HealthModule,
    FriendshipsModule,
    NotificationsModule,
    SharesModule,
    FriendProfileModule,
    FeedModule,
    IdentificationRequestsModule,
    LikesModule,
    ProposalsModule,
    CommentsModule,
    ReportsModule,
    ClientLogsModule,
    BadgesModule,
    PushModule,
    SyncModule,
    StorageCleanupModule,
    RetentionCleanupModule,
  ],
  providers: [
    { provide: APP_GUARD, useClass: ThrottlerGuard },
  ],
})
export class AppModule {}
