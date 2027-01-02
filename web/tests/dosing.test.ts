import { afterEach, describe, expect, it, vi } from 'vitest'
import { clarityAdvice, type AnalysisInput } from '../src/analysis/analyzer'
import { BrewSession, type BrewCue } from '../src/brewing/brewSession'
import { acceptedDose, doseProgress, doseStatus, recipeForDose, stableWeight, steppedDose } from '../src/brewing/dosing'
import { BrewSetup } from '../src/data/setup'
import { PRESET_RECIPES } from '../src/domain/library'
import { DEFAULT_SETTINGS } from '../src/domain/models'
import { scaled, type Recipe } from '../src/domain/recipe'
import { clearerAlternative, matchesMethod } from '../src/domain/recipeFilter'
import { FakeScale, memoryStorage } from './helpers'

// Same scenarios as BeanDosingTests.swift and AdviceTests.swift.

const preset = (id: string): Recipe => PRESET_RECIPES.find((r) => r.id === id)!
const NO_RINSE = { ...DEFAULT_SETTINGS, rinsePaper: false }

describe('weighing the beans', () => {
  it('rates the reading against the dose', () => {
    expect(doseStatus(0.2, 15)).toBe('empty')
    expect(doseStatus(12, 15)).toBe('under')
    expect(doseStatus(14.8, 15)).toBe('onTarget')
    expect(doseStatus(15.2, 15)).toBe('onTarget')
    expect(doseStatus(15.5, 15)).toBe('over')
    expect(doseStatus(NaN, 15)).toBe('empty')
  })

  it('clamps the progress', () => {
    expect(doseProgress(7.5, 15)).toBeCloseTo(0.5)
    expect(doseProgress(20, 15)).toBe(1)
    expect(doseProgress(-2, 15)).toBe(0)
    expect(doseProgress(5, 0)).toBe(0)
  })

  it('keeps the reading or falls back to the planned dose', () => {
    expect(acceptedDose(15.26, 15)).toBe(15.3)
    expect(acceptedDose(0.1, 15)).toBe(15)
    expect(acceptedDose(900, 15)).toBe(15)
    expect(acceptedDose(Infinity, 15)).toBe(15)
  })

  it('starts by weighing, pings once and Ready keeps the settled dose', () => {
    const recipe = preset('everyday-3-pour')
    const scale = new FakeScale()
    const cues: BrewCue[] = []
    let now = 0
    const session = new BrewSession(recipe, scale, () => NO_RINSE, (c) => cues.push(c), () => now)
    session.prepare()
    session.prepare()
    expect(session.phase).toBe('dosing')
    expect(scale.commands).toEqual(['dose'])
    for (let grams = 0; grams <= recipe.dose + 0.1; grams += 0.5) {
      now += 100
      session.ingest(grams, now)
    }
    // Settles 0.1 g over the plan, then the cup is lifted off.
    for (let i = 0; i < 12; i++) { now += 100; session.ingest(recipe.dose + 0.1, now) }
    for (let i = 0; i < 5; i++) { now += 100; session.ingest(0, now) }
    expect(cues).toEqual(['target'])
    // Ready straight from weighing keeps the settled dose; under 0.5 g off the recipe stays.
    session.ready()
    expect(session.phase).toBe('armed')
    expect(session.dose).toBeCloseTo(recipe.dose + 0.1, 5)
    expect(session.recipe).toBe(recipe)
    expect(scale.commands).toEqual(['dose', 'doseDone', 'prepare'])
  })

  it('scales the recipe from half a gram off', () => {
    const recipe = preset('everyday-3-pour')
    const scale = new FakeScale()
    let now = 0
    const session = new BrewSession(recipe, scale, () => NO_RINSE, () => undefined, () => now)
    session.prepare()
    session.tareDose()
    expect(scale.commands).toEqual(['dose', 'tare'])
    for (let i = 0; i < 12; i++) { now += 100; session.ingest(recipe.dose + 1, now) }
    session.ready()
    expect(session.recipe.dose).toBeCloseTo(recipe.dose + 1, 5)
    expect(session.recipe.steps.map((s) => s.time)).toEqual(recipe.steps.map((s) => s.time))
    expect(session.plannedRecipe).toBe(recipe)
    expect(recipeForDose(recipe, recipe.dose + 0.4)).toBe(recipe)
  })

  it('a settled weight ignores lifting the cup', () => {
    const steady: [number, number][] = Array.from({ length: 10 }, (_, i) => [i * 100, i % 2 ? 15.05 : 15.15])
    expect(stableWeight(steady, 900)).toBeCloseTo(15.1, 2)
    const lifting: [number, number][] = Array.from({ length: 10 }, (_, i) => [i * 100, 15 - i * 1.5])
    expect(stableWeight(lifting, 900)).toBeNull()
    expect(stableWeight(steady.slice(0, 3), 200)).toBeNull()
  })

  it('starts with rinsing when switched on, then weighs', () => {
    const scale = new FakeScale()
    const session = new BrewSession(preset('everyday-3-pour'), scale, () => DEFAULT_SETTINGS, () => undefined)
    session.prepare()
    expect(session.phase).toBe('rinsing')
    expect(scale.commands).toEqual([])
    session.rinseDone()
    expect(session.phase).toBe('dosing')
    expect(scale.commands).toEqual(['dose'])
    // Espresso has no paper to rinse.
    const shot = new BrewSession(preset('espresso-classic'), new FakeScale(), () => DEFAULT_SETTINGS, () => undefined)
    shot.prepare()
    expect(shot.phase).toBe('dosing')
    // Rinsing without weighing goes straight to Ready.
    const plain = new BrewSession(preset('everyday-3-pour'), new FakeScale(), () => ({ ...DEFAULT_SETTINGS, weighBeansFirst: false }), () => undefined)
    plain.prepare()
    plain.rinseDone()
    expect(plain.phase).toBe('preparing')
  })

  it('skips weighing when switched off or without a scale', () => {
    const scale = new FakeScale()
    const off = new BrewSession(preset('everyday-3-pour'), scale, () => ({ ...NO_RINSE, weighBeansFirst: false }), () => undefined)
    off.prepare()
    expect(off.phase).toBe('preparing')
    scale.isReady = false
    const noScale = new BrewSession(preset('everyday-3-pour'), scale, () => NO_RINSE, () => undefined)
    noScale.prepare()
    expect(noScale.phase).toBe('preparing')
    expect(noScale.dose).toBe(preset('everyday-3-pour').dose)
  })
})

describe('the beans on the coffee tile', () => {
  const begin = (settings = DEFAULT_SETTINGS) => {
    const scale = new FakeScale()
    const cues: BrewCue[] = []
    let now = 0
    const session = new BrewSession({ ...preset('everyday-3-pour'), dose: 15 }, scale, () => settings, (c) => cues.push(c), () => now)
    session.prepare()
    return {
      scale, cues, session,
      shown: () => session.state.get().weighingDose,
      hold: (grams: number) => { for (let i = 0; i < 12; i++) { now += 100; session.ingest(grams, now) } session.tick() },
      reconnect: () => { scale.isReady = false; session.tick(); scale.isReady = true; session.tick() },
    }
  }

  it('shows beans weighed while rinsing, and the step for the beans still comes', () => {
    const { session, scale, cues, shown, hold } = begin()
    expect(shown()).toBe(0)
    hold(9)
    expect(shown()).toBe(9)
    hold(15.1)
    expect(cues).toEqual(['target'])
    // Cup off, brewer on and zeroed: the dose stays.
    hold(-80)
    expect(shown()).toBeCloseTo(15.1)
    hold(400)
    session.tareDose()
    hold(0)
    expect(shown()).toBeCloseTo(15.1)
    session.rinseDone()
    expect(session.phase).toBe('dosing')
    expect(scale.commands).toEqual(['tare', 'dose'])
    session.ready()
    expect(session.dose).toBe(15.1)
    expect(shown()).toBeNull()
  })

  it('ignores the brewer, and a cup that is zeroed afterwards', () => {
    const brewer = begin()
    brewer.hold(400)
    expect(brewer.shown()).toBeNull()
    const cup = begin()
    cup.hold(15)
    cup.session.tareDose()
    cup.hold(0)
    expect(cup.shown()).toBe(0)
  })

  it('follows the beans while weighing', () => {
    const { session, shown, hold } = begin()
    hold(15.3)
    session.rinseDone()
    hold(0)
    hold(9)
    expect(shown()).toBe(9)
    hold(17)
    session.ready()
    expect(session.dose).toBe(17)
  })

  it('takes the dose without weighing', () => {
    for (const whileRinsing of [true, false]) {
      const { session, shown, hold } = begin()
      hold(15)
      if (!whileRinsing) session.rinseDone()
      session.setDose(18, (dose) => scaled(session.plannedRecipe, dose))
      session.useDoseUnweighed()
      hold(18.4)
      expect(shown()).toBeNull()
      session.rinseDone()
      expect(session.phase).toBe('preparing')
      session.ready()
      expect(session.dose).toBe(18)
    }
  })

  it('a dose set by hand replaces one that is off the scale again', () => {
    const { session, hold } = begin()
    hold(15)
    session.rinseDone()
    hold(0)
    session.setDose(18, (dose) => scaled(session.plannedRecipe, dose))
    session.ready()
    expect(session.dose).toBe(18)
  })

  it('zeroes the cup again when the scale comes back', () => {
    const { scale, shown, hold, reconnect } = begin()
    hold(15.1)
    hold(0)
    reconnect()
    expect(shown()).toBe(0)
    hold(120)
    hold(400)
    expect(scale.commands).toEqual(['tare'])
    const dosing = begin(NO_RINSE)
    dosing.reconnect()
    dosing.hold(120)
    dosing.hold(15.1)
    expect(dosing.scale.commands).toEqual(['dose', 'tare'])
    dosing.session.ready()
    expect(dosing.session.dose).toBe(15.1)
  })

  it('plus and minus go to the next half gram', () => {
    expect([17.7, 18, 18.5].map((g) => steppedDose(g, true))).toEqual([18, 18.5, 19])
    expect([18.3, 18, 17.5].map((g) => steppedDose(g, false))).toEqual([18, 17.5, 17])
  })
})

describe('recipe advice', () => {
  it('never suggests the brewed recipe', () => {
    for (const recipe of PRESET_RECIPES.filter((r) => r.method !== 'espresso')) {
      const alternative = clearerAlternative(recipe, PRESET_RECIPES)
      expect(alternative?.id).not.toBe(recipe.id)
      expect(alternative?.name).not.toBe(recipe.name)
      if (alternative) {
        expect(alternative.id.startsWith('template-')).toBe(false)
        expect(alternative.method).not.toBe('espresso')
        expect(matchesMethod(alternative, recipe.method === 'universal' ? null : recipe.method)).toBe(true)
      }
    }
  })

  it('points Rao V60 to another clear recipe and keeps the Switch on the Switch', () => {
    const rao = preset('rao-v60')
    const fromRao = clearerAlternative(rao, PRESET_RECIPES)!
    expect(fromRao.id).not.toBe(rao.id)
    expect(fromRao.taste.clarity).toBeGreaterThanOrEqual(rao.taste.clarity)
    const immersion = preset('switch-immersion')
    const fromSwitch = clearerAlternative(immersion, PRESET_RECIPES)!
    expect(matchesMethod(fromSwitch, 'switch')).toBe(true)
    expect(fromSwitch.taste.clarity).toBeGreaterThan(immersion.taste.clarity)
  })

  it('ignores a copy of the same recipe and espresso', () => {
    expect(clearerAlternative({ ...preset('rao-v60'), id: 'custom-rao' }, [preset('rao-v60')])).toBeNull()
    expect(clearerAlternative(preset('espresso-classic'), PRESET_RECIPES)).toBeNull()
  })

  const flatInput = (recipe: Recipe, filterFlow: AnalysisInput['filterFlow'], alternatives?: Recipe[]): AnalysisInput => ({
    recipe, samples: [], usedScale: false, totalTime: recipe.targetTime, finalWeight: recipe.water, dose: recipe.dose,
    waterTemp: recipe.temperature, roastLevel: 'light', daysOffRoast: 14, filterName: 'Paper', filterFlow, filterIdealRoast: null,
    grinder: null, feedback: ['flat'], history: [], alternatives,
  })

  it('without alternatives only the paper is suggested', () => {
    expect(clarityAdvice(preset('rao-v60'), flatInput(preset('rao-v60'), 'slow'))?.title).toBe('Try a faster paper')
    expect(clarityAdvice(preset('rao-v60'), flatInput(preset('rao-v60'), 'fast'))).toBeNull()
  })
})

describe('dose and yield changed by hand before the shot', () => {
  afterEach(() => vi.unstubAllGlobals())

  const espresso = (): Recipe => ({ ...PRESET_RECIPES.find((r) => r.method === 'espresso')!, dose: 18, water: 36,
    steps: [{ kind: 'preinfuse', time: 0 }, { kind: 'extract', time: 8, target: 36 }] })
  const start = () => {
    vi.stubGlobal('localStorage', memoryStorage())
    const setup = new BrewSetup(() => [espresso()], 'espresso')
    let now = 0
    const session = new BrewSession(setup.scaledRecipe, new FakeScale(), () => NO_RINSE, () => undefined, () => now)
    const weigh = (grams: number) => { for (let i = 0; i < 12; i++) { now += 100; session.ingest(grams, now) } }
    return { setup, session, weigh }
  }

  it('lets the yield follow the dose, and the dose follow a yield set by hand', () => {
    const { setup, session } = start()
    setup.patch({ dose: 20 })
    session.setDose(20, setup.recipeFor)
    expect([session.dose, session.recipe.water]).toEqual([20, 40])
    setup.setYield(50, 20)
    session.updateRecipe(setup.recipeFor)
    expect([session.dose, session.recipe.water, session.recipe.steps[1].target]).toEqual([20, 50, 50])
    session.setDose(18, setup.recipeFor)
    expect(session.recipe.water).toBe(45)
    // The recipe's own yield again, and another recipe starts without the change.
    setup.setYield(36, 18)
    expect(setup.value.yieldRatio).toBeNull()
    setup.setYield(45, 18)
    setup.select(espresso())
    expect(setup.scaledRecipe.water).toBe(36)
  })

  it('changes nothing after Ready', () => {
    const { setup, session, weigh } = start()
    session.prepare()
    weigh(18.7)
    session.ready()
    expect([session.dose, session.recipe.water]).toEqual([18.7, 37])
    session.updateRecipe(setup.recipeFor)
    session.setDose(20, setup.recipeFor)
    expect(session.dose, 'not after Ready').toBe(18.7)
  })
})
