import { AppVersionService } from '../app-version/app-version.service';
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
      {} as AppVersionService,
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
      {} as AppVersionService,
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
      {} as AppVersionService,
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
      {} as AppVersionService,
    );
    const setHeader = jest.fn();
    const send = jest.fn();

    await controller.reportMedia('rep-1', { setHeader, send } as never);

    expect(setHeader).toHaveBeenCalledWith('Content-Type', 'image/webp');
    expect(setHeader).toHaveBeenCalledWith('Cache-Control', 'no-store');
    expect(send).toHaveBeenCalledWith(Buffer.from('webp-bytes'));
  });

  it('getAppVersion / updateAppVersion : délègue à AppVersionService', async () => {
    const parsePlatform = jest.fn().mockReturnValue('android');
    const getRelease = jest.fn().mockResolvedValue({ latestVersionCode: 43 });
    const upsertRelease = jest.fn().mockResolvedValue({ latestVersionCode: 44 });
    const controller = new AdminController(
      {} as AdminService,
      {} as AuthService,
      { parsePlatform, getRelease, upsertRelease } as unknown as AppVersionService,
    );

    const current = await controller.getAppVersion('android');
    const updated = await controller.updateAppVersion('android', {
      latestVersionCode: 44,
      latestVersionName: '1.25.4',
    });

    expect(parsePlatform).toHaveBeenCalledWith('android');
    expect(getRelease).toHaveBeenCalledWith('android');
    expect(upsertRelease).toHaveBeenCalledWith('android', {
      latestVersionCode: 44,
      latestVersionName: '1.25.4',
    });
    expect(current).toEqual({ latestVersionCode: 43 });
    expect(updated).toEqual({ latestVersionCode: 44 });
  });
});
