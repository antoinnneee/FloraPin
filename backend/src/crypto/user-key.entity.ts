import {
  Column,
  CreateDateColumn,
  Entity,
  PrimaryColumn,
  UpdateDateColumn,
} from 'typeorm';

/** Coffre de clé privée EC P-256 doublement enveloppée côté client. */
@Entity('user_keys')
export class UserKey {
  @PrimaryColumn({ name: 'user_id', type: 'uuid' })
  userId: string;

  @Column({ name: 'key_version', type: 'int', default: 1 })
  keyVersion: number;

  @Column({ name: 'public_key', type: 'text' })
  publicKey: string;

  @Column({ name: 'encrypted_private_key_by_password', type: 'text' })
  encryptedPrivateKeyByPassword: string;

  @Column({ name: 'password_salt', type: 'text' })
  passwordSalt: string;

  @Column({ name: 'password_kdf_iterations', type: 'int', default: 200000 })
  passwordKdfIterations: number;

  @Column({ name: 'encrypted_private_key_by_recovery', type: 'text' })
  encryptedPrivateKeyByRecovery: string;

  @Column({ name: 'recovery_salt', type: 'text' })
  recoverySalt: string;

  @Column({ name: 'recovery_kdf_iterations', type: 'int', default: 200000 })
  recoveryKdfIterations: number;

  @CreateDateColumn({ name: 'created_at', type: 'timestamptz' })
  createdAt: Date;

  @UpdateDateColumn({ name: 'updated_at', type: 'timestamptz' })
  updatedAt: Date;
}
