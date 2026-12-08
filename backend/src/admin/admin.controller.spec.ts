import { AuthService } from '../auth/auth.service';
import { AdminController } from './admin.controller';
import { AdminService } from './admin.service';

describe('AdminController', () => {
  it('createPasswordReset : délègue à AuthService avec TTL 48 h par défaut', async () => {
    const expected = {
      userId: 'u-1',
      email: 'alice@example.com',
      displayName: 'Alice',
      token: 'abc',
      resetUrl: 'https://florapin.pattounecorp.ovh/reset?token=abc',
      expiresAt: new Date(),
    };
    const createManualPasswordReset = jest.fn().mockResolvedValue(expected);
    const controller = new AdminController(
      {} as AdminService,
      { createManualPasswordReset } as unknown as AuthService,
    );

    const res = await controller.createPasswordReset({
      email: 'alice@example.com',
    });

    expect(createManualPasswordReset).toHaveBeenCalledWith(
      'alice@example.com',
      48,
    );
    expect(res).toBe(expected);
  });

  it('createPasswordReset : respecte un TTL personnalisé', async () => {
    const createManualPasswordReset = jest.fn().mockResolvedValue({});
    const controller = new AdminController(
      {} as AdminService,
      { createManualPasswordReset } as unknown as AuthService,
    );

    await controller.createPasswordReset({
      email: 'alice@example.com',
      ttlHours: 12,
    });

    expect(createManualPasswordReset).toHaveBeenCalledWith(
      'alice@example.com',
      12,
    );
  });

  it('n’expose plus d’endpoint images dans le contrôleur admin', () => {
    expect('images' in AdminController.prototype).toBe(false);
  });

  it('reports / resolveReport : délègue à AdminService', async () => {
    const reports = jest.fn().mockResolvedValue({ items: [], total: 0 });
    const resolveReport = jest.fn().mockResolvedValue({ status: 'resolved' });
    const controller = new AdminController(
      { reports, resolveReport } as unknown as AdminService,
      {} as AuthService,
    );

    await controller.reports('open', 1, 20);
    await controller.resolveReport('rep-1', {
      action: 'dismiss',
      note: 'RAS',
    });

    expect(reports).toHaveBeenCalledWith('open', 1, 20);
    expect(resolveReport).toHaveBeenCalledWith('rep-1', 'dismiss', 'RAS');
  });

  it('reportMedia : définit Content-Type, Cache-Control et envoie le buffer', async () => {
    const reportMedia = jest.fn().mockResolvedValue({
      buffer: Buffer.from('webp-bytes'),
      contentType: 'image/webp',
    });
    const controller = new AdminController(
      { reportMedia } as unknown as AdminService,
      {} as AuthService,
    );
    const setHeader = jest.fn();
    const send = jest.fn();

    await controller.reportMedia('rep-1', { setHeader, send } as never);

    expect(setHeader).toHaveBeenCalledWith('Content-Type', 'image/webp');
    expect(setHeader).toHaveBeenCalledWith('Cache-Control', 'no-store');
    expect(send).toHaveBeenCalledWith(Buffer.from('webp-bytes'));
  });
});
