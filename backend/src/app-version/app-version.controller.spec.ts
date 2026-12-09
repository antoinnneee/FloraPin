import { AppVersionController } from './app-version.controller';
import { AppVersionService } from './app-version.service';

describe('AppVersionController', () => {
  it('getRelease : valide la plateforme et délègue à AppVersionService', async () => {
    const expected = {
      platform: 'android' as const,
      latestVersionCode: 44,
      latestVersionName: '1.25.4',
      minVersionCode: 1,
      releaseNotes: '',
      storeUrl: 'https://play.google.com/store/apps/details?id=com.florapin.app',
      updatedAt: null,
    };
    const parsePlatform = jest.fn().mockReturnValue('android');
    const getRelease = jest.fn().mockResolvedValue(expected);
    const controller = new AppVersionController({
      parsePlatform,
      getRelease,
    } as unknown as AppVersionService);

    const res = await controller.getRelease('android');

    expect(parsePlatform).toHaveBeenCalledWith('android');
    expect(getRelease).toHaveBeenCalledWith('android');
    expect(res).toBe(expected);
  });
});
