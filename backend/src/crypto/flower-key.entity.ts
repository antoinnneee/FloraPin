import {
  Column,
  CreateDateColumn,
  Entity,
  Index,
  PrimaryColumn,
  UpdateDateColumn,
} from 'typeorm';

/** Enveloppes ECIES-P256 des clés symétriques d'une fleur pour un destinataire. */
@Entity('flower_keys')
export class FlowerKey {
  @PrimaryColumn({ name: 'flower_id', type: 'uuid' })
  flowerId: string;

  @Index()
  @PrimaryColumn({ name: 'recipient_user_id', type: 'uuid' })
  recipientUserId: string;

  @Column({ name: 'wrapped_content_key', type: 'text' })
  wrappedContentKey: string;

  @Column({ name: 'wrapped_gps_key', type: 'text', nullable: true })
  wrappedGpsKey: string | null;

  @Column({ name: 'key_version', type: 'int', default: 1 })
  keyVersion: number;

  @CreateDateColumn({ name: 'created_at', type: 'timestamptz' })
  createdAt: Date;

  @UpdateDateColumn({ name: 'updated_at', type: 'timestamptz' })
  updatedAt: Date;
}
