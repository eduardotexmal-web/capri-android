// Making her yours, from her menu: what she calls you, how you want her to be (her chat), lines of
// yours she says now and then, and things to remember. Each one a panel of her guide with a line
// to type in; each can be skipped. Her chat also takes "call me Max" and "remember that…" (chat.js).

import { fmt } from './util.js';

const LINES_MAX = 30;
const MEMORIES_MAX = 30;

export class Custom {
  constructor({ guide, host, brain, capri, voice }) {
    this.guide = guide;
    this.host = host;
    this.brain = brain;
    this.capri = capri;
    this.voice = voice;
  }

  get t() {
    return this.brain.t.custom;
  }

  // "Make her yours" in her menu
  open() {
    return this.guide.scene(() => this.steps());
  }

  async steps() {
    const t = this.t;
    this.capri.perform('curious', this.capri.towardCenter());

    for (;;) {
      const custom = this.brain.custom;
      const id = await this.guide.ask({
        face: 'smug',
        line: t.menu,
        quote: t.menuHow,
        actions: [
          { id: 'name', label: t.name },
          { id: 'persona', label: t.persona },
          { id: 'myLines', label: t.lines },
          { id: 'memories', label: t.memories },
          { id: 'notifications', label: t.notifications, primary: true },
          { id: 'finish', label: t.done },
        ],
      });

      if (!id || id === 'finish') break;

      if (id === 'name') {
        const got = await this.field({
          line: t.name,
          quote: custom.userName
            ? fmt(t.nameNow, { name: custom.userName })
            : t.nameHow,
          placeholder: t.namePlaceholder,
        });
        if (!got) return;
        if (got.text) await this.save({ userName: got.text.slice(0, 24) });
      }

      if (id === 'persona') {
        const got = await this.field({
          line: t.persona,
          quote: custom.persona
            ? fmt(t.personaNow, { persona: custom.persona })
            : t.personaHow,
          placeholder: t.personaPlaceholder,
          clear: Boolean(custom.persona),
        });
        if (!got) return;
        if (got.action === 'clear') await this.save({ persona: '' });
        else if (got.text) await this.save({ persona: got.text.slice(0, 500) });
      }

      if (id === 'myLines') {
        if (!(await this.list('myLines', {
          line: t.lines, how: t.linesHow, count: t.linesCount,
          placeholder: t.linePlaceholder, max: LINES_MAX,
        }))) return;
      }

      if (id === 'memories') {
        if (!(await this.list('memories', {
          line: t.memories, how: t.memoriesHow, count: t.memoriesCount,
          placeholder: t.memoryPlaceholder, max: MEMORIES_MAX,
        }))) return;
      }

      if (id === 'notifications') {
        if (!(await this.notifications())) return;
      }
    }

    this.voice.play('hello');
    this.capri.perform('hop');
    await this.guide.ask({
      kind: 'done', face: 'laugh', line: t.saved, quote: t.savedHow,
      actions: [{ id: 'ok', label: t.done, primary: true }],
    });
  }

  async notifications() {
    const t = this.t;

    for (;;) {
      const config = await this.host.getConfig();
      const status = (key) => config[key] ? t.enabled : t.disabled;
      const actions = [
        { id: 'spontaneous', label: `${t.spontaneous}: ${status('capriMessagesEnabled')}` },
        { id: 'christmas', label: `${t.christmas}: ${status('capriChristmasEnabled')}` },
        { id: 'newYear', label: `${t.newYear}: ${status('capriNewYearEnabled')}` },
        { id: 'birthday', label: `${t.birthday}: ${status('capriBirthdayEnabled')}` },
        { id: 'birthdayDate', label: t.birthdayDate },
        { id: 'birthdayManual', label: t.birthdayManual },
        { id: 'back', label: t.back },
      ];

      const id = await this.guide.ask({
        face: 'look',
        line: t.notifications,
        quote: t.notificationsHow,
        actions,
      });

      if (!id || id === 'back') return true;

      const keys = {
        spontaneous: 'capriMessagesEnabled',
        christmas: 'capriChristmasEnabled',
        newYear: 'capriNewYearEnabled',
        birthday: 'capriBirthdayEnabled',
      };

      if (id === 'birthdayDate') {
        await this.setBirthdayDate();
        continue;
      }

      if (id === 'birthdayManual') {
        const granted = await this.host.requestCapriNotificationPermission();

        if (!granted) {
          await this.guide.ask({
            kind: 'error',
            face: 'wide',
            line: t.permissionDenied,
            actions: [{ id: 'ok', label: t.done, primary: true }],
          });
          continue;
        }

        const birthdayMessage = Math.random() < 0.5
          ? t.birthdayManualMessage
          : t.birthdayManualPlayfulMessage;

        const sent = this.host.sendCapriBirthdayGreeting(
          t.birthday,
          birthdayMessage
        );

        await this.guide.ask({
          kind: sent ? 'done' : 'error',
          face: sent ? 'laugh' : 'wide',
          line: sent ? t.greetingSent : t.permissionDenied,
          actions: [{ id: 'ok', label: t.done, primary: true }],
        });
        continue;
      }

      const key = keys[id];
      if (!key) continue;

      if (config[key]) {
        await this.host.setConfig({ [key]: false });
        continue;
      }

      if (id === 'birthday') {
        const month = Number(config.capriBirthdayMonth);
        const day = Number(config.capriBirthdayDay);
        const validDate = month >= 1 && month <= 12
          && day >= 1 && day <= new Date(2000, month, 0).getDate();

        if (!validDate) {
          const saved = await this.setBirthdayDate();
          if (!saved) continue;
        }
      }

      const granted = await this.host.requestCapriNotificationPermission();
      if (!granted) {
        await this.guide.ask({
          kind: 'error',
          face: 'wide',
          line: t.permissionDenied,
          actions: [{ id: 'ok', label: t.done, primary: true }],
        });
        continue;
      }

      await this.host.setConfig({ [key]: true });
    }
  }

  async setBirthdayDate() {
    const t = this.t;
    const got = await this.guide.askText({
      face: 'look',
      line: t.birthdayDate,
      quote: t.birthdayDateHow,
      placeholder: t.birthdayDatePlaceholder,
      send: t.save,
      actions: [{ id: 'skip', label: t.skip }],
    });

    if (!got || got.action) return false;

    const match = /^(\d{1,2})\s*\/\s*(\d{1,2})$/.exec(got.text.trim());
    if (!match) {
      await this.guide.ask({
        kind: 'error',
        face: 'wide',
        line: t.birthdayDateHow,
        actions: [{ id: 'ok', label: t.done }],
      });
      return false;
    }

    const day = Number(match[1]);
    const month = Number(match[2]);
    const maxDay = month >= 1 && month <= 12
      ? new Date(2000, month, 0).getDate()
      : 0;

    if (day < 1 || day > maxDay) {
      await this.guide.ask({
        kind: 'error',
        face: 'wide',
        line: t.birthdayDateHow,
        actions: [{ id: 'ok', label: t.done }],
      });
      return false;
    }

    await this.host.setConfig({
      capriBirthdayDay: day,
      capriBirthdayMonth: month,
    });
    return true;
  }

  // One line to type in: { text } (trimmed), { action: 'skip' | 'clear' }, or null if it went away.
  async field({ line, quote, placeholder, clear = false }) {
    const t = this.t;
    const got = await this.guide.askText({
      face: 'look', line, quote, placeholder, send: t.save,
      actions: [{ id: 'skip', label: t.skip }, ...(clear ? [{ id: 'clear', label: t.clear }] : [])],
    });
    return got && (got.action ? got : { text: got.text.trim() });
  }

  // A list you add to one at a time (your lines, what she remembers), until "done". False if it went away.
  async list(key, { line, how, count, placeholder, max }) {
    const t = this.t;
    for (;;) {
      const items = this.brain.custom[key] || [];
      const got = await this.guide.askText({
        face: items.length ? 'smug' : 'look',
        line,
        quote: items.length ? fmt(count, { count: items.length, last: items.at(-1) }) : how,
        placeholder,
        send: t.add,
        actions: [{ id: 'done', label: items.length ? t.done : t.skip }, ...(items.length ? [{ id: 'clear', label: t.clear }] : [])],
      });
      if (!got) return false;
      if (got.action === 'done') return true;
      if (got.action === 'clear') {
        await this.save({ [key]: [] });
        continue;
      }
      const text = got.text.trim().slice(0, 200);
      if (text) await this.save({ [key]: [...items.filter((i) => i !== text), text].slice(-max) });
    }
  }

  // Saved, and known right away (brain.custom), before the config comes back around.
  async save(patch) {
    Object.assign(this.brain.custom, patch);
    await this.host.setConfig(patch);
  }
}
