import {Routes} from '@angular/router';
import {Accounts} from './accounts/accounts';
import {BotUi} from './boot-ui/boot-ui';

import {CreditPage} from './credit/credit';

export const routes: Routes = [
  {path: 'credit', component: CreditPage},

  {path: "accounts", component: Accounts},
  {path : "bot", component : BotUi}

];
