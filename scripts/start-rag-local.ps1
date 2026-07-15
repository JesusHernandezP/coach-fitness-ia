$ErrorActionPreference = 'Stop'

if (-not $env:RAG_INTERNAL_TOKEN) {
  $bytes = [byte[]]::new(32)
  [Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
  $env:RAG_INTERNAL_TOKEN = [Convert]::ToHexString($bytes)
}

$env:RAG_ENABLED = 'true'

docker compose --profile rag up -d --build --wait --wait-timeout 180
docker compose --profile rag ps
