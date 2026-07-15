from app.engines import resolve_rag_engine


def test_defaults_to_custom_engine():
    assert resolve_rag_engine(None) == "custom"


def test_accepts_framework_engine():
    assert resolve_rag_engine("framework") == "framework"
