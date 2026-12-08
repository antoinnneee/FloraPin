import { Module } from '@nestjs/common';
import { TypeOrmModule } from '@nestjs/typeorm';
import { Album } from '../albums/album.entity';
import { Flower } from '../flowers/flower.entity';
import { Friendship } from '../friendships/friendship.entity';
import { GroupMember } from '../groups/group-member.entity';
import { Share } from '../shares/share.entity';
import { CryptoController } from './crypto.controller';
import { CryptoService } from './crypto.service';
import { FlowerKey } from './flower-key.entity';
import { UserKey } from './user-key.entity';

@Module({
  imports: [
    TypeOrmModule.forFeature([
      UserKey,
      FlowerKey,
      Flower,
      Friendship,
      Share,
      Album,
      GroupMember,
    ]),
  ],
  controllers: [CryptoController],
  providers: [CryptoService],
  exports: [CryptoService],
})
export class CryptoModule {}
