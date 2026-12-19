$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    if (!(Test-Path .venv/Scripts/python.exe)) {
        uv venv --python 3.12 .venv
        if ($LASTEXITCODE) { throw 'Failed to create Python environment' }
    }
    uv pip install --python .venv/Scripts/python.exe --no-cache pywhispercpp==1.5.1 numpy==2.5.5
    if ($LASTEXITCODE) { throw 'Failed to install ASR libraries' }
    $model = 'ggml-small-q5_1.bin'
    $expected = 'AE85E4A935D7A567BD102FE55AFC16BB595BDB618E11B2FC7591BC08120411BB'
    if (!(Test-Path $model)) {
        curl.exe -fsSL --retry 2 "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/$model" -o "$model.part"
        if ($LASTEXITCODE -or (Get-FileHash "$model.part").Hash -ne $expected) {
            throw 'Whisper download or integrity check failed'
        }
        Move-Item "$model.part" $model
    }
    if ((Get-FileHash $model).Hash -ne $expected) { throw 'Local model hash mismatch' }
} finally {
    Pop-Location
}
