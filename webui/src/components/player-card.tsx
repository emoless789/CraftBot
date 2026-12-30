import type { ReactNode } from "react"
import { Drumstick, Heart, MapPin, UserRound, Utensils, type LucideIcon } from "lucide-react"
import { AnimatePresence, motion } from "motion/react"

import { AnimatedNumber, PulseDot, SPRING_POP } from "@/components/motion"
import { Badge } from "@/components/ui/badge"
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card"
import { Progress } from "@/components/ui/progress"
import { formatCoords } from "@/lib/bot"
import { useI18n } from "@/lib/i18n"
import type { BotSnapshot } from "@/lib/types"
import { cn } from "@/lib/utils"

function StatTile({
  label,
  icon: Icon,
  iconClassName,
  value,
  unit,
  bar,
  hint,
  hintClassName,
}: {
  label: string
  icon: LucideIcon
  iconClassName?: string
  value: ReactNode
  unit?: string
  bar?: { value: number; indicatorClassName?: string }
  hint: ReactNode
  hintClassName?: string
}) {
  return (
    <div className="flex min-w-0 flex-col rounded-lg border border-border bg-background/60 p-3.5">
      <div className="flex items-center justify-between gap-2">
        <span className="text-[12.5px] font-medium text-muted-foreground">{label}</span>
        <Icon className={cn("size-4 shrink-0", iconClassName)} aria-hidden />
      </div>
      <div className="mt-2 flex min-w-0 flex-wrap items-baseline gap-x-1.5">
        <span className="text-2xl leading-8 font-semibold tracking-tight text-foreground tabular-nums">
          {value}
        </span>
        {unit && <span className="text-xs text-muted-foreground tabular-nums">{unit}</span>}
      </div>
      {bar && (
        <Progress
          value={bar.value}
          className="mt-2.5 h-1.5"
          indicatorClassName={bar.indicatorClassName}
        />
      )}
      <p className={cn("mt-2 text-[12.5px] leading-4 text-muted-foreground", hintClassName)}>{hint}</p>
    </div>
  )
}

/** 总览页顶部的玩家状态卡片：生命值、饥饿值（含饱和度）、坐标与快捷栏食物。 */
export function PlayerCard({ snapshot }: { snapshot: BotSnapshot }) {
  const { t } = useI18n()
  const { player } = snapshot

  if (!player) {
    return (
      <Card>
        <CardHeader>
          <CardTitle className="text-[15px]">{t("player.title")}</CardTitle>
          <CardDescription>{t("player.desc")}</CardDescription>
        </CardHeader>
        <CardContent>
          <div className="flex flex-col items-center gap-2 rounded-lg border border-dashed border-border px-4 py-9 text-center">
            <span className="mb-1 flex size-10 items-center justify-center rounded-full bg-accent text-accent-foreground">
              <UserRound className="size-5" aria-hidden />
            </span>
            <p className="text-sm font-medium">{t("player.empty.title")}</p>
            <p className="max-w-sm text-[13px] text-muted-foreground">{t("player.empty.desc")}</p>
          </div>
        </CardContent>
      </Card>
    )
  }

  const healthPercent = Math.max(0, Math.min(100, (player.health / player.maxHealth) * 100))
  const foodPercent = Math.max(0, Math.min(100, (player.food / 20) * 100))
  const lowHealth = healthPercent <= 30
  const noFood = player.hotbarFood === 0

  return (
    <Card>
      <CardHeader>
        <CardTitle className="text-[15px]">{t("player.title")}</CardTitle>
        <CardDescription>{t("player.desc")}</CardDescription>
        <CardAction>
          <AnimatePresence initial={false}>
            {player.eating && (
              <motion.span
                key="eating"
                initial={{ opacity: 0, scale: 0.75, y: -4 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                exit={{ opacity: 0, scale: 0.75, y: -4 }}
                transition={SPRING_POP}
              >
                <Badge tone="brand">
                  <PulseDot className="size-1.5" />
                  {t("player.eating")}
                </Badge>
              </motion.span>
            )}
          </AnimatePresence>
        </CardAction>
      </CardHeader>

      <CardContent>
        <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
          <StatTile
            label={t("player.health")}
            icon={Heart}
            iconClassName="fill-destructive/15 text-destructive"
            value={<AnimatedNumber value={player.health} format={(value) => value.toFixed(1)} />}
            unit={`/ ${player.maxHealth.toFixed(0)}`}
            bar={{ value: healthPercent, indicatorClassName: lowHealth ? "bg-destructive" : undefined }}
            hint={lowHealth ? t("player.lowHealth") : t("player.healthHint", { percent: Math.round(healthPercent) })}
            hintClassName={lowHealth ? "font-medium text-destructive" : undefined}
          />
          <StatTile
            label={t("player.hunger")}
            icon={Drumstick}
            iconClassName="fill-warning/15 text-warning"
            value={<AnimatedNumber value={player.food} />}
            unit="/ 20"
            bar={{ value: foodPercent }}
            hint={t("player.saturation", { value: player.saturation.toFixed(1) })}
          />
          <StatTile
            label={t("player.position")}
            icon={MapPin}
            iconClassName="text-muted-foreground"
            value={formatCoords(Math.floor(player.x), Math.floor(player.y), Math.floor(player.z))}
            hint={t("player.exact", {
              x: player.x.toFixed(1),
              y: player.y.toFixed(1),
              z: player.z.toFixed(1),
            })}
          />
          <StatTile
            label={t("player.hotbarFood")}
            icon={Utensils}
            iconClassName={noFood ? "text-muted-foreground" : "text-success"}
            value={<AnimatedNumber value={player.hotbarFood} />}
            hint={noFood ? t("player.hotbarHintEmpty") : t("player.hotbarHint")}
            hintClassName={noFood ? "text-warning" : undefined}
          />
        </div>
      </CardContent>
    </Card>
  )
}
