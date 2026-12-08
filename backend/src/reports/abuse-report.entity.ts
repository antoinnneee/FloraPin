import {
  Column,
  CreateDateColumn,
  Entity,
  Index,
  PrimaryGeneratedColumn,
} from 'typeorm';

export type ReportTargetType = 'flower' | 'comment' | 'user';
export type ReportReason =
  | 'inappropriate'
  | 'harassment'
  | 'spam'
  | 'illegal'
  | 'other';
export type ReportStatus = 'open' | 'resolved' | 'dismissed';

@Entity('abuse_reports')
export class AbuseReport {
  @PrimaryGeneratedColumn('uuid')
  id: string;

  @Column({ name: 'reporter_id', type: 'uuid' })
  reporterId: string;

  @Column({ name: 'target_user_id', type: 'uuid' })
  targetUserId: string;

  @Column({ name: 'target_type', type: 'text' })
  targetType: ReportTargetType;

  @Column({ name: 'flower_id', type: 'uuid', nullable: true })
  flowerId: string | null;

  @Column({ name: 'comment_id', type: 'uuid', nullable: true })
  commentId: string | null;

  @Column({ type: 'text' })
  reason: ReportReason;

  @Column({ type: 'text', default: '' })
  details: string;

  @Column({ name: 'disclosed_content_key', type: 'text', nullable: true })
  disclosedContentKey: string | null;

  @Index()
  @Column({ type: 'text', default: 'open' })
  status: ReportStatus;

  @Column({ name: 'resolution_note', type: 'text', nullable: true })
  resolutionNote: string | null;

  @Column({ name: 'resolved_at', type: 'timestamptz', nullable: true })
  resolvedAt: Date | null;

  @CreateDateColumn({ name: 'created_at', type: 'timestamptz' })
  createdAt: Date;
}
