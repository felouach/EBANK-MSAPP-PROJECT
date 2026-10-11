import { Component, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { catchError, Observable, of } from 'rxjs';
import { environment } from '../../environments/environment';
import { LoadingService } from '../services/loading';
import {FormsModule} from '@angular/forms';
import {AsyncPipe} from '@angular/common';
import {MarkdownComponent} from 'ngx-markdown';

@Component({
  selector: 'app-boot-ui',
  standalone: true,
  imports: [
    FormsModule,
    AsyncPipe,
    MarkdownComponent
  ],
  templateUrl: './boot-ui.html',
  styleUrl: './boot-ui.css'
})
export class BotUi {
  query: string = '';

  private http = inject(HttpClient);

  public loadingService = inject(LoadingService);

  private readonly conversationId = Array.from(crypto.getRandomValues(new Uint32Array(4))).join("-");
  response$!: Observable<string>;

  askAgent(): void {
    const query = this.query.trim();
    if (!query) return;
    this.response$ = this.http.get(`${environment.apiUrl}/EBANK-BOT/chat`, {
      params: { query, conversationId: this.conversationId },
      responseType: 'text'
    }).pipe(catchError(() => of('The chatbot is temporarily unavailable.')));
  }
}
