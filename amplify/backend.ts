import { defineBackend } from '@aws-amplify/backend';
import { data } from './data/resource';
import { carCodeAuth } from './functions/car-code-auth/resource';

defineBackend({ data, carCodeAuth });
