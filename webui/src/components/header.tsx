import { ChevronDown, Drumstick, Heart, Languages, MapPin, Monitor, Moon, Sun } from "lucide-react"
import { AnimatePresence, motion, useReducedMotion } from "motion/react"

import type { ConnectionState } from "@/hooks/use-bot-snapshot"
import type { Theme } from "@/hooks/use-theme"
import { AnimatedNumber, EASE_OUT, PulseDot, SPRING_SOFT } from "@/components/motion"
import { SidebarTrigger } from "@/components/ui/sidebar"
import { Badge, type BadgeTone } from "@/components/ui/badge"
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuLabel,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu"
import { Progress } from "@/components/ui/progress"
import { formatCoords } from "@/lib/bot"
import { LOCALES, useI18n, type Locale } from "@/lib/i18n"
import { usePage } from "@/lib/page"
import type { BotSnapshot } from "@/lib/types"
import { cn } from "@/lib/utils"

const CONNECTION_META: Record<
  ConnectionState,
  {
    labelKey: "header.connection.live" | "header.connection.connecting" | "header.connection.offline"
    tone: BadgeTone
  }
> = {
  live: { labelKey: "header.connection.live", tone: "success" },
  connecting: { labelKey: "header.connection.connecting", tone: "warning" },
  offline: { labelKey: "header.connection.offline", tone: "danger" },
}

const THEME_ICONS: Record<Theme, typeof Sun> = {
  system: Monitor,
  light: Sun,
  dark: Moon,
}

/** 语言下拉里每种语言的名称用其母语书写，不随当前界面语言变化。 */
const LOCALE_LABELS: Record<Locale, string> = {
  en: "English",
  zh: "简体中文",
}

/** 顶栏下拉触发器：与 douyin-spark 的 DropdownMenu 触发器一致（图标 + 旋转箭头）。 */
const MENU_TRIGGER =
  "group inline-flex h-8 cursor-pointer items-center gap-1 rounded-md px-2 text-[13px] font-medium text-secondary-foreground transition-colors outline-none hover:bg-accent hover:text-foreground focus-visible:ring-2 focus-visible:ring-ring/35 [&_svg]:size-4 [&_svg]:shrink-0 [&_svg]:text-muted-foreground"

export function Header({
  snapshot,
  connection,
  theme,
  onThemeChange,
}: {
  snapshot: BotSnapshot
  connection: ConnectionState
  theme: Theme
  onThemeChange: (theme: Theme) => void
}) {
  const { t, locale, setLocale } = useI18n()
  const { page } = usePage()
  const reduce = useReducedMotion()
  const conn = CONNECTION_META[connection]
  const player = snapshot.player ?? null
  const healthRatio = player ? Math.max(0, Math.min(1, player.health / player.maxHealth)) * 100 : 0
  const foodRatio = player ? Math.max(0, Math.min(1, player.food / 20)) * 100 : 0
  const lowHealth = player != null && healthRatio <= 30
  const ThemeIcon = THEME_ICONS[theme]

  return (
    <header className="sticky top-0 z-30 border-b border-border bg-background">
      <div className="mx-auto flex h-14 w-full max-w-[1600px] items-center gap-2 px-4 sm:gap-3 sm:px-6">
        <SidebarTrigger label={t("nav.toggle")} className="-ml-1.5" />
        <span className="hidden h-4 w-px bg-border sm:block" aria-hidden />
        <AnimatePresence mode="popLayout" initial={false}>
          <motion.span
            key={page}
            className="text-sm font-medium whitespace-nowrap"
            initial={{ opacity: 0, y: 8 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0, y: -8 }}
            transition={{ duration: 0.16, ease: EASE_OUT }}
          >
            {t(`page.${page}`)}
          </motion.span>
        </AnimatePresence>

        <div className="ml-auto flex items-center gap-2 sm:gap-3">
          <AnimatePresence initial={false}>
            {player && (
              <motion.div
                key="vitals"
                className="hidden items-center gap-2 sm:flex"
                initial={{ opacity: 0, y: -6 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.18, ease: EASE_OUT }}
              >
                <motion.span
                  className="flex items-center"
                  animate={lowHealth && !reduce ? { scale: [1, 1.22, 1] } : { scale: 1 }}
                  transition={
                    lowHealth && !reduce
                      ? { duration: 0.9, repeat: Infinity, ease: "easeInOut" }
                      : SPRING_SOFT
                  }
                >
                  <Heart
                    className={cn(
                      "size-4",
                      lowHealth ? "fill-destructive/20 text-destructive" : "fill-destructive/10 text-muted-foreground",
                    )}
                  />
                </motion.span>
                <Progress
                  value={healthRatio}
                  className="hidden w-24 sm:block"
                  indicatorClassName={lowHealth ? "bg-destructive" : undefined}
                />
                <span className="min-w-[3.75rem] text-xs tabular-nums text-muted-foreground">
                  <AnimatedNumber value={player.health} format={(value) => value.toFixed(1)} />/
                  {player.maxHealth.toFixed(0)}
                </span>
                <span className="flex items-center gap-2 border-l border-border pl-3" title={t("header.hunger")}>
                  <Drumstick className="size-4 fill-warning/15 text-muted-foreground" />
                  <Progress value={foodRatio} className="hidden w-20 sm:block" />
                  <span className="min-w-[2.75rem] text-xs tabular-nums text-muted-foreground">
                    <AnimatedNumber value={player.food} />/20
                  </span>
                </span>
                <span className="hidden items-center gap-1 text-xs whitespace-nowrap tabular-nums text-muted-foreground lg:flex">
                  <MapPin className="size-3" />
                  {formatCoords(Math.floor(player.x), Math.floor(player.y), Math.floor(player.z))}
                </span>
              </motion.div>
            )}
          </AnimatePresence>

          <Badge tone={conn.tone} className="gap-1.5" title={t(conn.labelKey)}>
            <PulseDot className={cn("size-1.5", connection === "connecting" && !reduce && "animate-pulse")} />
            <AnimatePresence mode="popLayout" initial={false}>
              <motion.span
                key={connection}
                initial={{ opacity: 0, y: 6 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.15, ease: EASE_OUT }}
              >
                {t(conn.labelKey)}
              </motion.span>
            </AnimatePresence>
          </Badge>

          <DropdownMenu>
            <DropdownMenuTrigger asChild>
              <button
                type="button"
                aria-label={t("header.language")}
                title={t("header.language")}
                className={MENU_TRIGGER}
              >
                <Languages aria-hidden="true" />
                <ChevronDown
                  className="transition-transform duration-150 group-data-[state=open]:rotate-180"
                  aria-hidden="true"
                />
              </button>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end">
              <DropdownMenuLabel>{t("header.language")}</DropdownMenuLabel>
              <DropdownMenuSeparator />
              <DropdownMenuRadioGroup value={locale} onValueChange={(value) => setLocale(value as Locale)}>
                {LOCALES.map((code) => (
                  <DropdownMenuRadioItem key={code} value={code}>
                    {LOCALE_LABELS[code]}
                  </DropdownMenuRadioItem>
                ))}
              </DropdownMenuRadioGroup>
            </DropdownMenuContent>
          </DropdownMenu>

          <DropdownMenu>
            <DropdownMenuTrigger asChild>
              <button
                type="button"
                aria-label={t("header.theme")}
                title={t("header.theme")}
                className={MENU_TRIGGER}
              >
                <AnimatePresence mode="popLayout" initial={false}>
                  <motion.span
                    key={theme}
                    className="flex items-center justify-center"
                    initial={{ rotate: -90, opacity: 0, scale: 0.5 }}
                    animate={{ rotate: 0, opacity: 1, scale: 1 }}
                    exit={{ rotate: 90, opacity: 0, scale: 0.5 }}
                    transition={SPRING_SOFT}
                  >
                    <ThemeIcon />
                  </motion.span>
                </AnimatePresence>
                <ChevronDown
                  className="transition-transform duration-150 group-data-[state=open]:rotate-180"
                  aria-hidden="true"
                />
              </button>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end">
              <DropdownMenuLabel>{t("header.theme")}</DropdownMenuLabel>
              <DropdownMenuSeparator />
              <DropdownMenuRadioGroup
                value={theme}
                onValueChange={(value) => onThemeChange(value as Theme)}
              >
                <DropdownMenuRadioItem value="system">
                  <Monitor />
                  {t("header.theme.system")}
                </DropdownMenuRadioItem>
                <DropdownMenuRadioItem value="light">
                  <Sun />
                  {t("header.theme.light")}
                </DropdownMenuRadioItem>
                <DropdownMenuRadioItem value="dark">
                  <Moon />
                  {t("header.theme.dark")}
                </DropdownMenuRadioItem>
              </DropdownMenuRadioGroup>
            </DropdownMenuContent>
          </DropdownMenu>
        </div>
      </div>
    </header>
  )
}
