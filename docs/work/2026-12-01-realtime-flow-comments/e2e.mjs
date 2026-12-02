// 실시간 흐름 주석(realtime-flow-comments) E2E. 계획서 7절의 표를 그대로 옮겼다.
//   node docs/work/2026-12-01-realtime-flow-comments/e2e.mjs before   고치기 전(origin/main) → shots/before/
//   node docs/work/2026-12-01-realtime-flow-comments/e2e.mjs after    고친 뒤 → shots/after/
// 전체를 `docker compose up -d --build`로 띄운 뒤 worktree 최상위에서 실행한다(약 1분).
//
// 주석과 문서만 바꾼 작업이라 전·후가 같아야 통과다. 가격은 실시간이라 숫자는 달라도 "움직인다"는 사실이 같아야 한다.

import { execFileSync } from 'node:child_process'
import { mkdirSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { runScenario } from '../../../scripts/lib/browser.mjs'

const BASE = process.env.BASE_URL ?? 'http://localhost:3000'
const ROOT = join(import.meta.dirname, '../../..')
const MODE = process.argv[2] ?? 'after'
const OUT = join(import.meta.dirname, 'shots', MODE)

const expect = (ok, message) => { if (!ok) throw new Error(message) }
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
const legendText = `document.querySelector('.legend')?.textContent ?? ''`

/** ms 동안 범례 글자가 몇 번 바뀌는지 센다. */
async function countLegendChanges(page, ms) {
  let last = await page.evaluate(legendText)
  let changes = 0
  for (const until = Date.now() + ms; Date.now() < until;) {
    await sleep(200)
    const now = await page.evaluate(legendText)
    if (now !== last) changes++
    last = now
  }
  return changes
}

await runScenario(import.meta, async ({ page, step }) => {
  // 1. 첫 화면: 종목 목록과 차트 범례가 있다(흐름 A로 연결이 열리고 REST로 첫 값을 받았다).
  await step('first-screen', async () => {
    await page.goto(BASE)
    await page.waitFor('.market-row', 60_000)
    await page.waitFor('.legend dd', 60_000)
    const rows = await page.evaluate(`document.querySelectorAll('.market-row').length`)
    expect(rows > 10, `종목 목록이 ${rows}줄뿐이다`)
  })

  // 2. 30초 동안 지켜본다: 범례가 15번 넘게 바뀐다(흐름 B로 매초 시세가 온다).
  await step('live-30s', async () => {
    const changes = await countLegendChanges(page, 30_000)
    mkdirSync(OUT, { recursive: true })
    writeFileSync(join(OUT, '02-live-30s.txt'), `30초 동안 범례가 바뀐 횟수: ${changes}\n`)
    expect(changes >= 15, `30초 동안 범례가 ${changes}번만 바뀌었다(15번 이상이어야 한다)`)
  })

  // 3. 다른 종목을 누른다: 선택이 옮겨 가고, 새 종목 범례가 10초 안에 3번 넘게 바뀐다(흐름 D로 옛 구독을 풀고 A-11로 새로 구독).
  await step('switch-market', async () => {
    const before = await page.evaluate(legendText)
    const index = await page.evaluate(`[...document.querySelectorAll('.market-row')].findIndex((e) => !e.hasAttribute('aria-current'))`)
    expect(index >= 0, '선택되지 않은 종목이 없다')
    await page.click('.market-row:not([aria-current])')
    await page.waitUntil(`document.querySelectorAll('.market-row')[${index}]?.getAttribute('aria-current') === 'true'`)
    await page.waitUntil(`(${legendText}) !== ${JSON.stringify(before)} && !!document.querySelector('.legend dd')`, 30_000)
    const changes = await countLegendChanges(page, 10_000)
    writeFileSync(join(OUT, '03-switch-market.txt'), `종목을 바꾼 뒤 10초 동안 범례가 바뀐 횟수: ${changes}\n`)
    expect(changes >= 3, `종목을 바꾼 뒤 10초 동안 범례가 ${changes}번만 바뀌었다(3번 이상이어야 한다)`)
  })

  // 4. nginx 설정 검사: 주석을 단 nginx.conf를 nginx가 그대로 읽는다.
  await step('nginx-test', async () => {
    // nginx -t는 결과를 stderr로 쓰므로 2>&1로 합쳐 받는다. 실패하면 종료 코드가 0이 아니라 예외가 난다.
    let full
    try {
      full = execFileSync('sh', ['-c', 'docker compose exec -T frontend nginx -t 2>&1'], { cwd: ROOT, encoding: 'utf8' })
    } catch (e) {
      full = String(e.stdout ?? e.message)
    }
    writeFileSync(join(OUT, '04-nginx-test.txt'), full)
    expect(/syntax is ok/.test(full) && /test is successful/.test(full), `nginx -t 실패: ${full}`)
  }, { shot: false })
})
