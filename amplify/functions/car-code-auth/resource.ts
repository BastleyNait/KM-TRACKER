import { defineFunction, secret } from '@aws-amplify/backend';

export const carCodeAuth = defineFunction({
  name: 'car-code-auth',
  entry: './handler.ts',
  environment: {
    // Se define en la consola de Amplify (Hosting → Secrets) o con: npx ampx sandbox secret set CAR_CODE
    CAR_CODE: secret('CAR_CODE'),
  },
});
