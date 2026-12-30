import { useId } from "react"
import { AnimatePresence, motion } from "motion/react"

import { EASE_OUT, SPRING_SOFT } from "@/lib/motion"
import { Label } from "@/components/ui/label"
import { Slider } from "@/components/ui/slider"
import { Switch } from "@/components/ui/switch"
import { useI18n } from "@/lib/i18n"
import type { BotConfig } from "@/lib/types"
import { cn } from "@/lib/utils"

/**
 * 分段选择（与 douyin-spark 的筛选/语言分段控件一致）：
 * 浅灰轨道内嵌卡片色胶囊，激活项用 layoutId 做弹簧滑动指示。
 */
function SegmentedPill({ layoutId }: { layoutId: string }) {
  return (
    <motion.span
      layoutId={layoutId}
      className="absolute inset-0 -z-10 rounded-md bg-card shadow-xs"
      transition={{ type: "spring", duration: 0.35, bounce: 0.2 }}
      aria-hidden="true"
    />
  )
}

const SEGMENT =
  "relative inline-flex h-7 shrink-0 cursor-pointer items-center justify-center gap-1.5 rounded-md px-2.5 text-[13px] font-medium transition-colors duration-200 ease-out outline-none focus-visible:ring-2 focus-visible:ring-ring/35"

export function SliderField({
  label,
  hint,
  value,
  display,
  min,
  max,
  step,
  onChange,
  presets,
}: {
  label: string
  hint: string
  value: number
  display: string
  min: number
  max: number
  step: number
  onChange: (value: number) => void
  presets?: number[]
}) {
  const id = useId()
  const presetPillId = `${id}-preset-pill`
  return (
    <div className="space-y-3">
      <div className="flex items-start justify-between gap-3">
        <div className="space-y-1">
          <Label htmlFor={id}>{label}</Label>
          <p className="m-0 text-xs leading-5 text-muted-foreground">{hint}</p>
        </div>
        <span className="flex h-4 shrink-0 items-center overflow-hidden text-xs font-medium tabular-nums text-muted-foreground">
          <motion.span
            key={display}
            className="block"
            initial={{ opacity: 0.3, y: 7 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.14, ease: EASE_OUT }}
          >
            {display}
          </motion.span>
        </span>
      </div>
      <Slider
        id={id}
        value={[value]}
        min={min}
        max={max}
        step={step}
        onValueChange={(values) => {
          if (values.length > 0) onChange(values[0])
        }}
      />
      {presets && (
        <div
          role="group"
          aria-label={label}
          className="inline-flex w-fit max-w-full flex-wrap gap-px rounded-lg bg-muted p-0.5"
        >
          {presets.map((preset) => {
            const active = preset === value
            return (
              <button
                key={preset}
                type="button"
                aria-pressed={active}
                onClick={() => onChange(preset)}
                className={cn(
                  SEGMENT,
                  "tabular-nums",
                  active ? "text-foreground" : "text-secondary-foreground hover:text-foreground",
                )}
              >
                {active && <SegmentedPill layoutId={presetPillId} />}
                {preset}
              </button>
            )
          })}
        </div>
      )}
    </div>
  )
}

export function SwitchField({
  label,
  hint,
  checked,
  onChange,
}: {
  label: string
  hint: string
  checked: boolean
  onChange: (checked: boolean) => void
}) {
  const id = useId()
  return (
    <div className="flex items-start justify-between gap-4 rounded-lg border border-border bg-background/60 p-3.5 transition-colors hover:border-foreground/15">
      <div className="space-y-1">
        <Label htmlFor={id}>{label}</Label>
        <p className="m-0 text-xs leading-5 text-muted-foreground">{hint}</p>
      </div>
      <Switch id={id} checked={checked} onCheckedChange={onChange} />
    </div>
  )
}

/** 分段选择（两个选项 + 下方随选择切换的说明文字），探索策略和清理规则模式共用。 */
function ChoiceControl<T extends string>({
  label,
  value,
  options,
  onChange,
}: {
  label: string
  value: T
  options: { value: T; label: string; hint: string }[]
  onChange: (value: T) => void
}) {
  const active = options.find((option) => option.value === value)
  const pillId = `${useId()}-choice-pill`
  return (
    <div className="space-y-3">
      <Label>{label}</Label>
      <div
        role="radiogroup"
        aria-label={label}
        className="inline-flex w-full max-w-md gap-px rounded-lg bg-muted p-0.5"
      >
        {options.map((option) => {
          const selected = option.value === value
          return (
            <button
              key={option.value}
              type="button"
              role="radio"
              aria-checked={selected}
              onClick={() => onChange(option.value)}
              className={cn(
                SEGMENT,
                "flex-1",
                selected ? "text-foreground" : "text-secondary-foreground hover:text-foreground",
              )}
            >
              {selected && <SegmentedPill layoutId={pillId} />}
              {option.label}
            </button>
          )
        })}
      </div>
      <div className="relative min-h-5 overflow-hidden">
        <AnimatePresence mode="popLayout" initial={false}>
          <motion.p
            key={value}
            initial={{ opacity: 0, y: 10 }}
            animate={{ opacity: 1, y: 0 }}
            exit={{ opacity: 0, y: -10 }}
            transition={{ duration: 0.16, ease: EASE_OUT }}
            className="m-0 text-xs leading-5 text-muted-foreground"
          >
            {active?.hint}
          </motion.p>
        </AnimatePresence>
      </div>
    </div>
  )
}

export function StrategyControl({
  value,
  onChange,
}: {
  value: BotConfig["exploreStrategy"]
  onChange: (value: BotConfig["exploreStrategy"]) => void
}) {
  const { t } = useI18n()
  const options = [
    { value: "surface" as const, label: t("settings.explore.surface"), hint: t("settings.explore.surfaceHint") },
    { value: "tunnel" as const, label: t("settings.explore.tunnel"), hint: t("settings.explore.tunnelHint") },
  ]
  return <ChoiceControl label={t("settings.explore.strategy")} value={value} options={options} onChange={onChange} />
}

export function DropModeControl({
  value,
  onChange,
}: {
  value: BotConfig["dropMode"]
  onChange: (value: BotConfig["dropMode"]) => void
}) {
  const { t } = useI18n()
  const options = [
    { value: "blacklist" as const, label: t("settings.clean.blacklist"), hint: t("settings.clean.blacklistHint") },
    { value: "whitelist" as const, label: t("settings.clean.whitelist"), hint: t("settings.clean.whitelistHint") },
  ]
  return <ChoiceControl label={t("settings.clean.mode")} value={value} options={options} onChange={onChange} />
}

export function DamageActionControl({
  value,
  onChange,
}: {
  value: BotConfig["damageAction"]
  onChange: (value: BotConfig["damageAction"]) => void
}) {
  const { t } = useI18n()
  const options = [
    {
      value: "continue" as const,
      label: t("settings.combat.onDamageContinue"),
      hint: t("settings.combat.onDamageContinueHint"),
    },
    {
      value: "stop" as const,
      label: t("settings.combat.onDamageStop"),
      hint: t("settings.combat.onDamageStopHint"),
    },
  ]
  return <ChoiceControl label={t("settings.combat.onDamage")} value={value} options={options} onChange={onChange} />
}

export function InfoRow({
  label,
  value,
  mono = true,
  index = 0,
}: {
  label: string
  value: string
  mono?: boolean
  index?: number
}) {
  return (
    <motion.div
      initial={{ opacity: 0, x: -10 }}
      animate={{ opacity: 1, x: 0 }}
      transition={{ ...SPRING_SOFT, delay: 0.06 + index * 0.05 }}
      className="flex items-start justify-between gap-3 px-3.5 py-2.5 text-[13px]"
    >
      <span className="shrink-0 text-muted-foreground">{label}</span>
      <span className={cn("min-w-0 text-right break-all tabular-nums", mono && "font-mono text-xs")}>{value}</span>
    </motion.div>
  )
}
