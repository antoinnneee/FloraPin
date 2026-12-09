import { Column, Entity, PrimaryColumn, UpdateDateColumn } from 'typeorm';

export type AppPlatform = 'android' | 'desktop';

/** Dernière version publiée d'une application cliente, pilotée depuis l'admin. */
@Entity('app_releases')
export class AppRelease {
  @PrimaryColumn({ type: 'text' })
  platform: AppPlatform;

  @Column({ name: 'latest_version_code', type: 'integer' })
  latestVersionCode: number;

  @Column({ name: 'latest_version_name', type: 'text' })
  latestVersionName: string;

  @Column({ name: 'min_version_code', type: 'integer', default: 1 })
  minVersionCode: number;

  @Column({ name: 'release_notes', type: 'text', default: '' })
  releaseNotes: string;

  @Column({ name: 'store_url', type: 'text', default: '' })
  storeUrl: string;

  @UpdateDateColumn({ name: 'updated_at', type: 'timestamptz' })
  updatedAt: Date;
}
