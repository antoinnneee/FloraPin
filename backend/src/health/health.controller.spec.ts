import { ServiceUnavailableException } from '@nestjs/common';
import { DataSource } from 'typeorm';
import { HealthController } from './health.controller';

describe('HealthController', () => {
  it('renvoie 200 ok quand PostgreSQL répond à SELECT 1', async () => {
    const query = jest.fn().mockResolvedValue([{ '?column?': 1 }]);
    const controller = new HealthController({ query } as unknown as DataSource);

    const res = await controller.check();

    expect(query).toHaveBeenCalledWith('SELECT 1');
    expect(res.status).toBe('ok');
    expect(res.database).toBe('up');
    expect(typeof res.uptimeSeconds).toBe('number');
  });

  it('renvoie 503 si PostgreSQL échoue', async () => {
    const query = jest.fn().mockRejectedValue(new Error('db down'));
    const controller = new HealthController({ query } as unknown as DataSource);

    await expect(controller.check()).rejects.toBeInstanceOf(
      ServiceUnavailableException,
    );
  });
});
