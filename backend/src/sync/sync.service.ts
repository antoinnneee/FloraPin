import { Injectable } from '@nestjs/common';
import { InjectRepository } from '@nestjs/typeorm';
import { MoreThanOrEqual, Repository } from 'typeorm';
import { Flower } from '../flowers/flower.entity';
import {
  CreateFlowerResult,
  FlowerResponse,
  FlowersService,
} from '../flowers/flowers.service';
import { PushItemDto } from './dto/sync.dto';

export interface SyncPullResult {
  serverTime: string;
  flowers: (FlowerResponse & { clientId: string | null })[];
  deletedIds: string[];
}

export interface SyncPushItemResult extends CreateFlowerResult {
  localId: string;
}

/**
 * Synchronisation hors-ligne (NODE-19) :
 * - pull : delta des fleurs créées/maj + ids supprimés depuis `since` ;
 * - push : envoi par lot des captures locales (création), renvoie les URLs
 *   d'upload et le mapping localId → fleur serveur.
 *
 * Stratégie de conflit : last-write-wins côté client (il applique le delta).
 */
@Injectable()
export class SyncService {
  constructor(
    @InjectRepository(Flower)
    private readonly flowers: Repository<Flower>,
    private readonly flowersService: FlowersService,
  ) {}

  async pull(ownerId: string, since?: Date): Promise<SyncPullResult> {
    // CURRENT_TIMESTAMP date du début de transaction dans PostgreSQL.
    // Une écriture non validée à la première lecture doit rester dans le
    // prochain delta, y compris si elle est validée après la réponse.
    const [bound] = await this.flowers.query<{ cursor: Date }[]>(`
      SELECT LEAST(statement_timestamp(), min(xact_start)) AS cursor
      FROM pg_stat_activity
      WHERE datname = current_database() AND usename = current_user
        AND xact_start IS NOT NULL
    `);
    const changed = await this.flowers.find({
      where: since
        ? { ownerId, updatedAt: MoreThanOrEqual(since) }
        : { ownerId },
      order: { updatedAt: 'ASC' },
    });

    const deleted = since
      ? await this.flowers.find({
          where: { ownerId, deletedAt: MoreThanOrEqual(since) },
          withDeleted: true,
        })
      : [];

    const keys = new Map(changed.map((f) => [
      f.id,
      f.clientId?.replace(/^legacy:(\d+):-?\d+$/, '$1'),
    ]));
    const views = await this.flowersService.toResponseMany(changed, ownerId);
    return {
      serverTime: bound.cursor.toISOString(),
      // Ne pas exposer ces clés dans les vues partagées.
      flowers: views.map((view) => ({
        ...view,
        clientId: keys.get(view.id) ?? null,
      })),
      deletedIds: deleted.map((f) => f.id),
    };
  }

  /**
   * Pousse un lot de captures locales. Idempotent par `localId` : le client
   * envoie un identifiant stable (UUID ou ancien compteur Room)
   * réutilisé tel quel à chaque retry. `FlowersService.create` déduplique sur
   * (owner, clientId) et renvoie la fleur existante au lieu d'un doublon quand la
   * réponse d'un push précédent a été perdue. On échoue tôt par item : un item
   * fautif n'empêche pas les précédents d'être persistés côté serveur.
   */
  async push(
    ownerId: string,
    items: PushItemDto[],
  ): Promise<SyncPushItemResult[]> {
    const results: SyncPushItemResult[] = [];
    for (const item of items) {
      const created = await this.flowersService.create(
        ownerId,
        item,
        item.localId,
        { allowDeletedIdempotency: true },
      );
      results.push({ localId: item.localId, ...created });
    }
    return results;
  }
}
