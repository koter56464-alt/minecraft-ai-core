#requires -Version 7.2
param(
    [Parameter(Mandatory)] [string] $BridgeConfig,
    [Parameter(Mandatory)] [string] $LlamaCompletion,
    [Parameter(Mandatory)] [string] $Model
)

$ErrorActionPreference = 'Stop'
$bridge = Get-Content -LiteralPath $BridgeConfig -Raw | ConvertFrom-Json
if ($bridge.host -ne '127.0.0.1' -or !$bridge.requireAuth -or !$bridge.token) {
    throw 'Use an authenticated MCP Fabric bridge bound to 127.0.0.1.'
}
$llama = (Resolve-Path -LiteralPath $LlamaCompletion).Path
$modelFile = (Resolve-Path -LiteralPath $Model).Path
$rpc = "http://127.0.0.1:$([int]$bridge.port)/rpc"
$headers = @{ Authorization = "Bearer $($bridge.token)" }

function Invoke-BridgeCommand([string] $Command) {
    $body = @{ method = 'command.run'; params = @{ command = $Command } } | ConvertTo-Json -Compress
    $response = Invoke-RestMethod -Uri $rpc -Method Post -ContentType 'application/json' -Headers $headers -Body $body -TimeoutSec 2
    if ($null -eq $response.result) { throw 'MCP Fabric returned no command result.' }
    return $response.result
}

function Read-Mission {
    $result = Invoke-BridgeCommand 'mcaicore-c4-bridge status'
    if (!$result.success -or $result.resultValue -ne 1) { throw 'The C4 MCP status command is unavailable.' }
    return $result.output -join ' '
}

function Get-Plan([string] $Ticket, [int] $Attempt, [string] $Reason, [int] $Confirmed) {
    $grammar = 'root ::= "NEAR" | "WIDE" | "ABORT"'
    $instruction = 'Choose NEAR initially and consider WIDE after a path, planning, or progress failure.'
    if ($Reason -eq 'MAX_RADIUS_EXCEEDED') {
        $grammar = 'root ::= "WIDE" | "ABORT"'
        $instruction = 'The prior route exceeded the working radius. Choose WIDE to continue or ABORT to stop.'
    }
    $prompt = @"
Choose a plan for a Minecraft agent gathering 16 oak logs and returning to its recorded home.
The agent has confirmed $Confirmed logs. Planning attempt: $Attempt of 3. Last result: $Reason.
NEAR uses a working radius of 32 blocks. WIDE allows 64 blocks. ABORT ends the mission.
$instruction
Output only the chosen plan.
Answer:
"@
    $info = [System.Diagnostics.ProcessStartInfo]::new($llama)
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardOutput = $true
    foreach ($argument in @('-m', $modelFile, '-p', $prompt, '-n', '8', '-c', '1024',
            '--threads', '1', '--threads-batch', '1', '--temp', '0', '--grammar', $grammar,
            '--no-display-prompt', '--no-warmup', '--simple-io', '--color', 'off', '--no-conversation')) {
        $info.ArgumentList.Add($argument)
    }
    $process = [System.Diagnostics.Process]::Start($info)
    try {
        $deadline = [Diagnostics.Stopwatch]::StartNew()
        while (!$process.WaitForExit(300)) {
            if ((Read-Mission) -notmatch "ticket=$Ticket(?:,|\])") { return }
            if ($deadline.Elapsed.TotalSeconds -ge 10) { throw 'C4 model response timed out.' }
        }
        $plan = ($process.StandardOutput.ReadToEnd().Trim() -creplace ' \[end of text\]$', '')
        if ($process.ExitCode -ne 0 -or $plan -cnotmatch '^(NEAR|WIDE|ABORT)$') {
            throw 'Expected one valid C4 plan from llama-completion.'
        }
        return $plan
    } finally {
        if (!$process.HasExited) {
            $process.Kill()
            $process.WaitForExit()
        }
        $process.Dispose()
    }
}

Write-Output 'Waiting for a local /mcaicore-c4 oak llm mission.'
$activeSeen = $false
$lastTicket = ''
while ($true) {
    $status = Read-Mission
    if ($status -match 'phase=(PLANNING|MINING|RETURNING)') { $activeSeen = $true }
    if ($activeSeen -and $status -match 'phase=(SUCCEEDED|FAILED|CANCELLED)') {
        Write-Output $status
        break
    }
    if ($status -match 'phase=PLANNING.*confirmed=(\d+), planNumber=([1-3]), ticket=([a-f0-9-]{36}), reason=([A-Z0-9_]+)') {
        $confirmed = [int]$Matches[1]
        $attempt = [int]$Matches[2]
        $ticket = $Matches[3]
        $reason = $Matches[4]
        if ($ticket -ne $lastTicket) {
            $lastTicket = $ticket
            $plan = Get-Plan $ticket $attempt $reason $confirmed
            if ($plan) {
                $result = Invoke-BridgeCommand "mcaicore-c4-bridge plan $ticket $plan"
                $accepted = $result.success -and $result.resultValue -eq 1
                Write-Output "C4 attempt $attempt model=$plan accepted=$accepted"
            }
        }
    }
    Start-Sleep -Milliseconds 300
}
