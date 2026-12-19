$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Speech
$voice = [System.Speech.Synthesis.SpeechSynthesizer]::new()
$stream = [IO.MemoryStream]::new()
try {
    $voice.SelectVoice('Microsoft Haruka Desktop')
    $format = [System.Speech.AudioFormat.SpeechAudioFormatInfo]::new(24000, 16, 1)
    $voice.SetOutputToAudioStream($stream, $format)
    [Console]::InputEncoding = [Text.UTF8Encoding]::new($false)
    $voice.Speak([Console]::In.ReadToEnd())
    $voice.SetOutputToNull()
    $stream.WriteTo([Console]::OpenStandardOutput())
} finally {
    $voice.Dispose()
    $stream.Dispose()
}
