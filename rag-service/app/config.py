from functools import lru_cache

from pydantic import Field, SecretStr, model_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=None, extra="ignore")

    database_url: str = Field(alias="RAG_DATABASE_URL")
    internal_token: SecretStr = Field(alias="RAG_INTERNAL_TOKEN", min_length=32)
    groq_api_key: SecretStr = Field(alias="GROQ_API_KEY")
    groq_model: str = Field("llama-3.3-70b-versatile", alias="RAG_GROQ_MODEL")
    groq_timeout_seconds: float = Field(15.0, alias="RAG_GROQ_TIMEOUT_SECONDS", gt=0)
    framework_enabled: bool = Field(True, alias="RAG_FRAMEWORK_ENABLED")
    embedding_model: str = Field("intfloat/multilingual-e5-small", alias="RAG_EMBEDDING_MODEL")
    embedding_revision: str = Field(
        "614241f622f53c4eeff9890bdc4f31cfecc418b3",
        alias="RAG_EMBEDDING_REVISION",
    )
    model_local_files_only: bool = Field(False, alias="RAG_MODEL_LOCAL_FILES_ONLY")
    min_vector_similarity: float = Field(0.78, alias="RAG_MIN_VECTOR_SIMILARITY")
    max_file_bytes: int = Field(15 * 1024 * 1024, alias="RAG_MAX_FILE_BYTES", gt=0)
    max_pages: int = Field(50, alias="RAG_MAX_PAGES", ge=1, le=50)
    chunk_max_chars: int = Field(1200, alias="RAG_CHUNK_MAX_CHARS", ge=100)
    chunk_overlap_chars: int = Field(200, alias="RAG_CHUNK_OVERLAP_CHARS", ge=0)
    retrieval_candidates: int = Field(20, alias="RAG_RETRIEVAL_CANDIDATES", ge=1, le=100)
    citation_snippet_chars: int = Field(280, alias="RAG_CITATION_SNIPPET_CHARS", ge=40)

    @model_validator(mode="after")
    def validate_limits(self) -> "Settings":
        if not 0.0 <= self.min_vector_similarity <= 1.0:
            raise ValueError("RAG_MIN_VECTOR_SIMILARITY must be between 0 and 1")
        if self.chunk_overlap_chars >= self.chunk_max_chars:
            raise ValueError("RAG_CHUNK_OVERLAP_CHARS must be smaller than chunk size")
        return self


@lru_cache
def get_settings() -> Settings:
    return Settings()
