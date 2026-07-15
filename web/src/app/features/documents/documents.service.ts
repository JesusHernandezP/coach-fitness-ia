import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { environment } from '../../../environments/environment';
import { KnowledgeDocument, KnowledgeStatus } from './document.models';

@Injectable({ providedIn: 'root' })
export class DocumentsService {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiUrl}/knowledge`;

  status() {
    return this.http.get<KnowledgeStatus>(`${this.base}/status`);
  }

  listDocuments() {
    return this.http.get<KnowledgeDocument[]>(`${this.base}/documents`);
  }

  upload(file: File) {
    const body = new FormData();
    body.append('file', file, file.name);
    return this.http.post<KnowledgeDocument>(`${this.base}/documents`, body);
  }
}
