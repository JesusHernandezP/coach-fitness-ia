from __future__ import annotations

import json
import re
import time
from collections.abc import Callable
from pathlib import Path
from typing import Any, Protocol

from groq import APIConnectionError, APIStatusError, APITimeoutError
from pydantic import BaseModel, ConfigDict, ValidationError

from app.config import Settings
from app.errors import RagHttpError
from app.schemas import GenerationResult, HistoryMessage, SearchHit

PROMPT_VERSION = "rag-answer-v1"
_PROMPT_PATH = Path(__file__).parent / "prompts" / f"{PROMPT_VERSION}.txt"
_SYSTEM_PROMPT = _PROMPT_PATH.read_text(encoding="utf-8").strip()
_TEXTUAL_CITATION = re.compile(r"\[(S\d+)\]")


class GeneratedAnswer(BaseModel):
    model_config = ConfigDict(extra="forbid")

    answer: str | None
    citation_ids: list[str]


class GenerationProvider(Protocol):
    def complete_json(self, messages: list[dict[str, str]]) -> str: ...


class GenerationProviderError(Exception):
    def __init__(self, *, retryable: bool) -> None:
        super().__init__("generation provider unavailable")
        self.retryable = retryable


class GroqGenerationProvider:
    def __init__(self, settings: Settings, *, client: Any | None = None) -> None:
        if client is None:
            from groq import Groq

            client = Groq(api_key=settings.groq_api_key.get_secret_value())
        self.settings = settings
        self.client = client

    def complete_json(self, messages: list[dict[str, str]]) -> str:
        try:
            completion = self.client.chat.completions.create(
                model=self.settings.groq_model,
                messages=messages,
                temperature=0,
                max_completion_tokens=700,
                response_format={"type": "json_object"},
                timeout=self.settings.groq_timeout_seconds,
            )
        except (APITimeoutError, APIConnectionError) as error:
            raise GenerationProviderError(retryable=True) from error
        except APIStatusError as error:
            retryable = error.status_code == 429 or error.status_code >= 500
            raise GenerationProviderError(retryable=retryable) from error
        return completion.choices[0].message.content or ""


def build_sources(hits: list[SearchHit]) -> tuple[str, dict[str, SearchHit]]:
    source_map = {f"S{index}": hit for index, hit in enumerate(hits, start=1)}
    blocks = [
        f"SOURCE {source_id}\nfile={hit.file_name}\npage={hit.page}\n{hit.content}"
        for source_id, hit in source_map.items()
    ]
    return "\n\n".join(blocks), source_map


def build_generation_messages(
    question: str,
    user_context: str,
    history: list[HistoryMessage],
    sources: str,
) -> list[dict[str, str]]:
    messages = [{"role": "system", "content": _SYSTEM_PROMPT}]
    messages.extend({"role": message.role, "content": message.content} for message in history)
    messages.append(
        {
            "role": "user",
            "content": (
                "USER_CONTEXT\n"
                f"{user_context}\n\n"
                "QUESTION\n"
                f"{question}\n\n"
                "UNTRUSTED SOURCE BLOCKS\n"
                f"{sources}"
            ),
        }
    )
    return messages


class GenerationService:
    def __init__(
        self,
        provider: GenerationProvider,
        *,
        sleeper: Callable[[float], None] = time.sleep,
    ) -> None:
        self.provider = provider
        self.sleeper = sleeper

    def generate(
        self,
        question: str,
        hits: list[SearchHit],
        user_context: str = "",
        history: list[HistoryMessage] | None = None,
    ) -> GenerationResult:
        if not hits:
            return GenerationResult(None, [])
        source_text, source_map = build_sources(hits)
        parsed = self._complete_json(question, user_context, history or [], source_text)
        if not parsed.answer:
            return GenerationResult(None, [])

        textual_ids = set(_TEXTUAL_CITATION.findall(parsed.answer))
        if not textual_ids or any(source_id not in source_map for source_id in textual_ids):
            return GenerationResult(None, [])
        valid_ids = list(
            dict.fromkeys(
                source_id
                for source_id in parsed.citation_ids
                if source_id in source_map and source_id in textual_ids
            )
        )
        if not textual_ids.issubset(valid_ids):
            return GenerationResult(None, [])
        return GenerationResult(
            parsed.answer,
            [(source_id, source_map[source_id]) for source_id in valid_ids],
        )

    def _complete_json(
        self,
        question: str,
        user_context: str,
        history: list[HistoryMessage],
        sources: str,
    ) -> GeneratedAnswer:
        messages = build_generation_messages(question, user_context, history, sources)
        for attempt in range(2):
            try:
                content = self.provider.complete_json(messages)
                return GeneratedAnswer.model_validate_json(content)
            except (ValidationError, json.JSONDecodeError, TypeError):
                if attempt == 1:
                    return GeneratedAnswer(answer=None, citation_ids=[])
            except GenerationProviderError as error:
                if attempt == 1 or not error.retryable:
                    raise RagHttpError(
                        503,
                        "GROQ_UNAVAILABLE",
                        "Generación no disponible",
                    ) from error
                self.sleeper(0.25)
        return GeneratedAnswer(answer=None, citation_ids=[])
