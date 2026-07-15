from __future__ import annotations

import logging
from typing import Any

logger = logging.getLogger("rag-service")


def log_operation(operation: str, **fields: Any) -> None:
    logger.info("rag_operation=%s fields=%s", operation, fields)
