ALTER TABLE chat_messages
ADD COLUMN rag_metadata JSONB NOT NULL DEFAULT '{}'::jsonb;
