"""Add document version column.

Revision ID: 20260716_0002
Revises: 20260713_0001
Create Date: 2026-07-16
"""

from alembic import op

revision = "20260716_0002"
down_revision = "20260713_0001"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.execute(
        """
        ALTER TABLE rag.documents
        ADD COLUMN IF NOT EXISTS version INTEGER NOT NULL DEFAULT 1
            CHECK (version >= 1)
        """
    )


def downgrade() -> None:
    op.execute("ALTER TABLE rag.documents DROP COLUMN IF EXISTS version")
