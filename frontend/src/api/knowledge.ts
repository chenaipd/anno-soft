import { del, get, post } from './request'

export interface KnowledgeDoc {
  id: number
  fileName: string
  chunkCount: number
  fileSize: number
  createTime: string
}

export interface KnowledgeStatus {
  ragEnabled: boolean
  ragStoreReady: boolean
  storePath: string
  embeddingModel: string
  docCount: number
  chunkCount: number
}

export function getKnowledgeStatus(): Promise<KnowledgeStatus> {
  return get('/knowledge/status')
}

export function listKnowledgeDocs(): Promise<KnowledgeDoc[]> {
  return get('/knowledge/docs')
}

export function uploadKnowledgeDoc(file: File): Promise<KnowledgeDoc> {
  const formData = new FormData()
  formData.append('file', file)
  return post('/knowledge/docs', formData, {
    timeout: 60_000,
    headers: { 'Content-Type': 'multipart/form-data' },
  })
}

export function deleteKnowledgeDoc(id: number): Promise<void> {
  return del(`/knowledge/docs/${id}`)
}
