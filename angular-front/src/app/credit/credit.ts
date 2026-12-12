import { ChangeDetectorRef, Component, inject, OnInit } from '@angular/core';
import { HttpClient, HttpErrorResponse, HttpHeaders, HttpParams } from '@angular/common/http';
import { FormsModule } from '@angular/forms';
import { DatePipe, DecimalPipe } from '@angular/common';
import { firstValueFrom } from 'rxjs';
import Keycloak from 'keycloak-js';

interface Credit {
  reference: string;
  amount: number;
  months: number;
  channel: 'ANGULAR' | 'TELEGRAM';
  status: 'PENDING' | 'ACCEPTED' | 'REFUSED';
  submittedAt: string;
  decidedAt: string | null;
  reason: string | null;
}

interface Dashboard {
  pending: number;
  accepted: number;
  refused: number;
  averageDecisionSeconds: number | null;
}

interface Notice {
  eventId: string;
  reference: string;
  status: Credit['status'];
  reason: string;
  occurredAt: string;
}

@Component({
  selector: 'app-credit',
  imports: [FormsModule, DatePipe, DecimalPipe],
  templateUrl: './credit.html',
})
export class CreditPage implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly changes = inject(ChangeDetectorRef);
  private readonly identity = new Keycloak({
    url: location.origin + '/auth',
    realm: 'ebank',
    clientId: 'ebank-angular',
  });

  ready = false;
  loggedIn = false;
  client = false;
  advisor = false;
  busy = false;
  error = '';
  reference = '';
  code = '';
  codeExpiry = '';
  amount: number | null = null;
  months: number | null = null;
  confirmation: { amount: number; months: number } | null = null;
  credits: Credit[] = [];
  notices: Notice[] = [];
  dashboard: Dashboard | null = null;
  from = '';
  to = '';
  selected: Credit | null = null;
  reason = '';

  async ngOnInit(): Promise<void> {
    await this.run(async () => {
      this.loggedIn = await this.identity.init({ pkceMethod: 'S256', checkLoginIframe: false });
      this.ready = true;
      this.client = this.identity.hasRealmRole('client');
      this.advisor = this.identity.hasRealmRole('advisor');
      if (this.loggedIn) await this.load();
    });
  }

  login(): void {
    void this.identity.login({ redirectUri: location.origin + '/credit' });
  }

  logout(): void {
    void this.identity.logout({ redirectUri: location.origin + '/credit' });
  }

  status(value: Credit['status']): string {
    return { PENDING: 'En attente', ACCEPTED: 'Acceptée', REFUSED: 'Refusée' }[value];
  }

  prepare(): void {
    if (this.amount !== null && this.months !== null) {
      this.confirmation = { amount: this.amount, months: this.months };
      this.reference = '';
    }
  }

  submit(): void {
    const input = this.confirmation;
    if (!input) return;
    void this.run(async () => {
      const result = await firstValueFrom(this.http.post<Credit>('/CREDIT/credits', input,
        { headers: await this.headers() }));
      this.reference = result.reference;
      this.confirmation = null;
      this.amount = this.months = null;
      await this.load();
    });
  }

  link(): void {
    void this.run(async () => {
      const result = await firstValueFrom(this.http.post<{ code: string; expiresAt: string }>(
        '/CREDIT/telegram-link', null, { headers: await this.headers() }));
      this.code = result.code;
      this.codeExpiry = result.expiresAt;
    });
  }

  refresh(): void {
    void this.run(() => this.load());
  }

  decide(status: 'ACCEPTED' | 'REFUSED'): void {
    const selected = this.selected;
    if (!selected || !this.reason.trim()) return;
    void this.run(async () => {
      await firstValueFrom(this.http.post('/CREDIT/advisor/credits/' + selected.reference + '/decision',
        { status, reason: this.reason }, { headers: await this.headers() }));
      this.selected = null;
      this.reason = '';
      await this.load();
    });
  }

  private async load(): Promise<void> {
    const headers = await this.headers();
    if (this.advisor) {
      let params = new HttpParams();
      if (this.from) params = params.set('from', this.from);
      if (this.to) params = params.set('to', this.to);
      [this.credits, this.dashboard] = await Promise.all([
        firstValueFrom(this.http.get<Credit[]>('/CREDIT/advisor/credits', { headers, params })),
        firstValueFrom(this.http.get<Dashboard>('/CREDIT/advisor/dashboard', { headers, params })),
      ]);
    } else if (this.client) {
      [this.credits, this.notices] = await Promise.all([
        firstValueFrom(this.http.get<Credit[]>('/CREDIT/credits', { headers })),
        firstValueFrom(this.http.get<Notice[]>('/CREDIT/notifications', { headers })),
      ]);
    }
  }

  private async headers(): Promise<HttpHeaders> {
    await this.identity.updateToken(30);
    return new HttpHeaders({ Authorization: 'Bearer ' + this.identity.token });
  }

  private async run(action: () => Promise<void>): Promise<void> {
    if (this.busy) return;
    this.busy = true;
    this.error = '';
    try {
      await action();
    } catch (error) {
      const status = error instanceof HttpErrorResponse ? error.status : 0;
      this.error = ({
        400: 'Vérifiez les champs saisis.',
        401: 'La session a expiré. Reconnectez-vous.',
        403: 'Votre compte ne permet pas cette opération.',
        409: 'Cette demande a déjà été traitée. Actualisez la liste.',
      } as Record<number, string>)[status] ?? 'Le service est indisponible. Réessayez.';
    } finally {
      this.busy = false;
      this.changes.markForCheck();
    }
  }
}
