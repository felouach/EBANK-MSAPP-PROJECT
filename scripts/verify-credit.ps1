param([string]$BaseUrl = 'http://localhost:8080')
$ErrorActionPreference = 'Stop'

function New-DemoHeaders([string]$User) {
    $token = Invoke-RestMethod "$BaseUrl/auth/realms/ebank/protocol/openid-connect/token" -Method Post -Body @{
        client_id = 'ebank-demo-tests'
        grant_type = 'password'
        username = $User
        password = 'Ebank-demo-2026!'
    }
    return @{ Authorization = "Bearer $($token.access_token)" }
}

function Assert-Status($Response, [int]$Expected) {
    if ([int]$Response.StatusCode -ne $Expected) {
        throw "HTTP attendu $Expected, obtenu $($Response.StatusCode)"
    }
}

$client = New-DemoHeaders 'client1'
$other = New-DemoHeaders 'client2'
$advisor = New-DemoHeaders 'conseiller'
$endpoint = "$BaseUrl/CREDIT"
$credit = Invoke-RestMethod "$endpoint/credits" -Headers $client -Method Post -ContentType 'application/json' -Body '{"amount":12000,"months":24}'
if ($credit.status -ne 'PENDING' -or $credit.channel -ne 'ANGULAR') { throw 'État de dépôt invalide' }

Assert-Status (Invoke-WebRequest "$endpoint/credits/$($credit.reference)" -Headers $other -SkipHttpErrorCheck) 404
Assert-Status (Invoke-WebRequest "$endpoint/advisor/dashboard" -Headers $client -SkipHttpErrorCheck) 403
$decisionUri = "$endpoint/advisor/credits/$($credit.reference)/decision"
$decision = '{"status":"ACCEPTED","reason":"Dossier fictif complet"}'
Assert-Status (Invoke-WebRequest $decisionUri -Headers $client -Method Post -ContentType 'application/json' -Body $decision -SkipHttpErrorCheck) 403

$before = Invoke-RestMethod "$endpoint/advisor/dashboard" -Headers $advisor
$updated = Invoke-RestMethod $decisionUri -Headers $advisor -Method Post -ContentType 'application/json' -Body $decision
if ($updated.status -ne 'ACCEPTED' -or $updated.reason -ne 'Dossier fictif complet') { throw 'Décision invalide' }
Assert-Status (Invoke-WebRequest $decisionUri -Headers $advisor -Method Post -ContentType 'application/json' -Body $decision -SkipHttpErrorCheck) 409
$after = Invoke-RestMethod "$endpoint/advisor/dashboard" -Headers $advisor
if ($after.accepted -ne ($before.accepted + 1) -or $after.pending -ne ($before.pending - 1)) {
    throw 'Compteurs incohérents'
}

$notifications = @()
for ($attempt = 0; $attempt -lt 20; $attempt++) {
    $notifications = @((Invoke-RestMethod "$endpoint/notifications" -Headers $client) |
        Where-Object reference -eq $credit.reference)
    if ($notifications.Count -gt 0) { break }
    Start-Sleep -Seconds 1
}
if ($notifications.Count -ne 1) { throw 'Notification absente ou dupliquée' }
"Parcours Angular, droits, décision et notification validés pour $($credit.reference)."
