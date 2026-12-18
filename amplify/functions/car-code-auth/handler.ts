import { timingSafeEqual } from 'node:crypto';
import type { AppSyncAuthorizerHandler } from 'aws-lambda';

/** Deja pasar solo las llamadas que traen el código secreto de la camioneta. */
export const handler: AppSyncAuthorizerHandler = async (event) => {
  const expected = process.env.CAR_CODE ?? '';
  const given = event.authorizationToken ?? '';
  const ok =
    expected.length >= 6 &&
    given.length === expected.length &&
    timingSafeEqual(Buffer.from(given), Buffer.from(expected));
  return { isAuthorized: ok, ttlOverride: 300 };
};
