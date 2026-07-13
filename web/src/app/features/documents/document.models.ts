export type DocumentStatus = 'PROCESSING' | 'READY' | 'FAILED';

export interface KnowledgeStatus {
  enabled: boolean;
  available: boolean;
}

export interface KnowledgeDocument {
  id: string;
  fileName: string;
  status: DocumentStatus;
  pageCount: number;
  ocrPageCount: number;
  chunkCount: number;
  createdAt: string;
}
