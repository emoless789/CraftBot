import { useEffect, useRef, type ReactNode } from "react"
import { Info } from "lucide-react"
import { motion, useReducedMotion } from "motion/react"

import { AppSidebar } from "@/components/app-sidebar"
import { Header } from "@/components/header"
import { MissionControl } from "@/components/mission-control"
import { MiningControls } from "@/components/mining-controls"
import { PlayerCard } from "@/components/player-card"
import {
  AppMotionConfig,
  Collapse,
  PageTransition,
  SPRING_SOFT,
  Stagger,
  StaggerItem,
} from "@/components/motion"
import {
  AutoCleanSettingsPage,
  AutoEatSettingsPage,
  CombatSettingsPage,
  ExploreSettingsPage,
  MiningSettingsPage,
  SystemSettingsPage,
} from "@/components/settings/pages"
import { SettingsProvider } from "@/components/settings/context"
import { TargetsCard } from "@/components/targets-card"
import { Toaster } from "@/components/toast"
import { Alert, AlertDescription, AlertTitle } from "@/components/ui/alert"
import { SidebarInset, SidebarProvider } from "@/components/ui/sidebar"
import { TooltipProvider } from "@/components/ui/tooltip"
import { useBotSnapshot } from "@/hooks/use-bot-snapshot"
import { useTheme } from "@/hooks/use-theme"
import { I18nProvider, useI18n, type Translate } from "@/lib/i18n"
import { usePage } from "@/lib/page"
import { toast } from "@/lib/toast"
import type { BotSnapshot } from "@/lib/types"

/** 服务端还在连接 / 第一帧快照还没到时显示。 */
function BootScreen() {
  const { t } = useI18n()
  const reduce = useReducedMotion()
  return (
    <div className="flex min-h-dvh flex-col items-center justify-center gap-5 px-6 text-center">
      <motion.div
        className="space-y-1.5"
        initial={{ opacity: 0, y: 10 }}
        animate={{ opacity: 1, y: 0 }}
        transition={{ ...SPRING_SOFT, delay: 0.08 }}
      >
        <p className="text-base font-semibold tracking-tight">{t("boot.title")}</p>
        <p className="mx-auto max-w-md text-[13px] text-muted-foreground">{t("boot.desc")}</p>
      </motion.div>
      <div className="flex items-center gap-1.5" aria-hidden>
        {[0, 1, 2].map((index) => (
          <motion.span
            key={index}
            className="size-1.5 rounded-full bg-foreground/70"
            animate={reduce ? undefined : { opacity: [0.25, 1, 0.25], scale: [0.85, 1.15, 0.85] }}
            transition={{ duration: 1.2, repeat: Infinity, delay: index * 0.16, ease: "easeInOut" }}
          />
        ))}
      </div>
    </div>
  )
}

function WorldBanner() {
  const { t } = useI18n()
  return (
    <Alert>
      <Info />
      <AlertTitle>{t("world.title")}</AlertTitle>
      <AlertDescription>{t("world.desc")}</AlertDescription>
    </Alert>
  )
}

/** 机器人从运行中变成空闲时弹一条结果提示（手动 Stop 已经由按钮自己提示，这里跳过 "Stopped ..."；缺少工具由 notice 弹专用 Toast）。 */
function useRunFinishedToast(snapshot: BotSnapshot | null, t: Translate) {
  const wasBusy = useRef(false)
  useEffect(() => {
    if (!snapshot) return
    const previous = wasBusy.current
    wasBusy.current = snapshot.busy
    if (!previous || snapshot.busy) return
    const summary = snapshot.lastSummary
    if (
      !summary ||
      summary.startsWith("Stopped") ||
      summary.startsWith("Nothing") ||
      summary.startsWith("Missing tool")
    ) {
      return
    }
    toast.success(summary.startsWith("Mined") ? t("toast.runComplete") : t("toast.runEnded"), {
      description: summary,
    })
  }, [snapshot, t])
}

/** 机器人发布的新提醒（目前是缺少工具）：按 notice.id 去重，新提醒到达时弹错误 Toast（页面首次加载时的旧提醒不重放）。 */
function useBotNoticeToast(snapshot: BotSnapshot | null, t: Translate) {
  const seenId = useRef<number | null>(null)
  const mounted = useRef(false)
  useEffect(() => {
    if (!snapshot) return
    const notice = snapshot.notice
    if (!mounted.current) {
      mounted.current = true
      seenId.current = notice?.id ?? null
      return
    }
    if (!notice) {
      // 热重载后机器人模块换新、notice 清空：下次新提醒（id 重新从 1 开始）仍要能触发
      seenId.current = null
      return
    }
    if (notice.id === seenId.current) return
    seenId.current = notice.id
    if (notice.kind === "missing_tool") {
      toast.error(t("toast.missingTool"), { description: notice.message, duration: 8000 })
    }
  }, [snapshot, t])
}

function SinglePage({ children }: { children: ReactNode }) {
  return <div className="w-full">{children}</div>
}

function PageContent({ snapshot }: { snapshot: BotSnapshot }) {
  const { page } = usePage()

  switch (page) {
    case "mining":
      return (
        <SinglePage>
          <MiningControls snapshot={snapshot} />
        </SinglePage>
      )
    case "targets":
      return (
        <SinglePage>
          <TargetsCard snapshot={snapshot} />
        </SinglePage>
      )
    case "settings-mining":
      return (
        <SinglePage>
          <MiningSettingsPage />
        </SinglePage>
      )
    case "settings-explore":
      return (
        <SinglePage>
          <ExploreSettingsPage />
        </SinglePage>
      )
    case "settings-combat":
      return (
        <SinglePage>
          <CombatSettingsPage />
        </SinglePage>
      )
    case "settings-auto-eat":
      return (
        <SinglePage>
          <AutoEatSettingsPage />
        </SinglePage>
      )
    case "settings-auto-clean":
      return (
        <SinglePage>
          <AutoCleanSettingsPage />
        </SinglePage>
      )
    case "settings-system":
      return (
        <SinglePage>
          <SystemSettingsPage />
        </SinglePage>
      )
    default:
      return (
        <Stagger className="grid items-start gap-5 lg:grid-cols-2">
          <StaggerItem className="lg:col-span-2">
            <PlayerCard snapshot={snapshot} />
          </StaggerItem>
          <StaggerItem>
            <MissionControl snapshot={snapshot} />
          </StaggerItem>
          <StaggerItem>
            <TargetsCard snapshot={snapshot} />
          </StaggerItem>
        </Stagger>
      )
  }
}

function Dashboard() {
  const { t } = useI18n()
  const { page } = usePage()
  const { snapshot, connection } = useBotSnapshot()
  const { theme, setTheme } = useTheme()
  useRunFinishedToast(snapshot, t)
  useBotNoticeToast(snapshot, t)

  if (!snapshot) {
    return <BootScreen />
  }

  return (
    <SettingsProvider snapshot={snapshot}>
      <TooltipProvider>
        <SidebarProvider>
          <AppSidebar snapshot={snapshot} />
          <SidebarInset>
            <Header snapshot={snapshot} connection={connection} theme={theme} onThemeChange={setTheme} />

            <main className="relative mx-auto w-full max-w-[1600px] flex-1 px-4 pt-6 pb-12 sm:px-6">
              {/* 页面主体与页脚共用同一个容器宽度，单页卡片、总览网格和页脚左右边缘始终对齐 */}
              <div className="w-full">
                <Collapse open={!snapshot.inWorld} className="mb-4">
                  <WorldBanner />
                </Collapse>

                <PageTransition pageKey={page}>
                  <PageContent snapshot={snapshot} />
                </PageTransition>

                <motion.footer
                  className="mt-10 flex flex-col items-center justify-between gap-1 border-t border-border pt-4 text-xs text-muted-foreground sm:flex-row"
                  initial={{ opacity: 0 }}
                  animate={{ opacity: 1 }}
                  transition={{ delay: 0.25, duration: 0.4 }}
                >
                  <span>{t("footer.line", { version: snapshot.version, port: snapshot.port })}</span>
                  <span className="max-w-full truncate font-mono">{snapshot.configPath}</span>
                </motion.footer>
              </div>
            </main>
          </SidebarInset>
        </SidebarProvider>
      </TooltipProvider>
      <Toaster />
    </SettingsProvider>
  )
}

export default function App() {
  return (
    <AppMotionConfig>
      <I18nProvider>
        <Dashboard />
      </I18nProvider>
    </AppMotionConfig>
  )
}
