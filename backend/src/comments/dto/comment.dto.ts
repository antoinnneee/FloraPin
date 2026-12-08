import {
  ArrayMaxSize,
  IsArray,
  IsIn,
  IsInt,
  IsOptional,
  IsString,
  IsUUID,
  MaxLength,
} from 'class-validator';

/** Corps de POST flowers/{id}/comments : texte en clair (v0) ou chiffré (v1). */
export class CreateCommentDto {
  @IsOptional()
  @IsString()
  @MaxLength(1000)
  body?: string;

  @IsOptional()
  @IsInt()
  @IsIn([0, 1])
  encryptionVersion?: number;

  @IsOptional()
  @IsString()
  @MaxLength(8192)
  encryptedBody?: string;

  @IsOptional()
  @IsArray()
  @ArrayMaxSize(20)
  @IsUUID('4', { each: true })
  mentionedUserIds?: string[];

  /**
   * Réponse citée : id du commentaire auquel on répond (optionnel). Le serveur
   * aplatit vers la racine si la cible est elle-même une réponse (fil à un seul
   * niveau).
   */
  @IsOptional()
  @IsUUID()
  replyToId?: string;
}

/** Corps de PATCH flowers/{id}/comments/{commentId} : le nouveau texte. */
export class UpdateCommentDto {
  @IsOptional()
  @IsString()
  @MaxLength(1000)
  body?: string;

  @IsOptional()
  @IsInt()
  @IsIn([0, 1])
  encryptionVersion?: number;

  @IsOptional()
  @IsString()
  @MaxLength(8192)
  encryptedBody?: string;

  @IsOptional()
  @IsArray()
  @ArrayMaxSize(20)
  @IsUUID('4', { each: true })
  mentionedUserIds?: string[];
}
