import { type ClientSchema, a, defineData } from '@aws-amplify/backend';
import { carCodeAuth } from '../functions/car-code-auth/resource';

/**
 * Datos de Hunter Km. Los tiempos van en milisegundos (como en la app) y como Float,
 * porque el Int de GraphQL solo llega a 32 bits.
 * "changedAt" es la hora del último cambio en el celular; con eso se decide qué versión gana.
 * (Amplify agrega solo sus propios createdAt / updatedAt.)
 *
 * Seguridad: todas las llamadas llevan el código secreto de la camioneta en el header
 * Authorization, y la función car-code-auth lo compara con el secreto CAR_CODE.
 */
const schema = a.schema({
  Trip: a
    .model({
      driver: a.string().required(),
      startedAt: a.float().required(),
      endedAt: a.float(),
      km: a.float().required(),
      source: a.string().required(),
      discarded: a.boolean().required(),
      odoStart: a.integer(),
      odoEnd: a.integer(),
      changedAt: a.float().required(),
    })
    .authorization((allow) => [allow.custom()]),

  Refuel: a
    .model({
      payer: a.string().required(),
      at: a.float().required(),
      soles: a.float().required(),
      autonomyBefore: a.integer(),
      autonomyAfter: a.integer(),
      odometer: a.integer(),
      note: a.string(),
      deleted: a.boolean().required(),
      changedAt: a.float().required(),
    })
    .authorization((allow) => [allow.custom()]),
});

export type Schema = ClientSchema<typeof schema>;

export const data = defineData({
  schema,
  authorizationModes: {
    defaultAuthorizationMode: 'lambda',
    lambdaAuthorizationMode: {
      function: carCodeAuth,
      timeToLiveInSeconds: 300,
    },
  },
});
