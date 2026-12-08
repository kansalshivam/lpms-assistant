/*
 * The assistant's side panel. Add it to the admin console:
 *
 *   <script src="/lpms-assistant/lpms-assistant.js"></script>
 *   <lpms-assistant id="assistant"></lpms-assistant>
 *
 *   const assistant = document.getElementById('assistant');
 *   assistant.getToken = async () => accessToken;   // the admin's Keycloak access token
 *
 *   assistant.open()          Help -> "Ask the assistant"
 *   assistant.messageTeam()   Help -> "Reach out to us"
 *   assistant.close()
 *
 * Optional:
 *   <lpms-assistant api="/lpms-assistant">      where the backend is
 *   <lpms-assistant console-base="/console">    put before a page when an "Open ..." link is clicked
 *   event "lpms-assistant-open" {page, name}    call preventDefault() and use your own router instead
 *   event "lpms-assistant-toggle" {open}        the panel was opened or closed
 *   CSS --lpms-assistant-top (on the page)      height of your header, so the panel starts below it
 *   CSS --lpms-assistant-width (set by the panel on <html>)   use as padding-right, so the page makes room
 */
(() => {
  'use strict';
  if (customElements.get('lpms-assistant')) return;

  const TEXT = {
    title: 'Ask the assistant',
    intro: 'Ask how to configure templates, forms, workflows, fees or users.',
    ask: 'Ask a question',
    send: 'Send',
    close: 'Close assistant',
    reading: 'Reading…',
    open: 'Open',
    removed: 'Personal details were removed from your message before it went to the assistant.',
    notAvailable: 'The assistant isn’t available for this login.',
    failed: 'Couldn’t answer just now. Everything else on the page works as usual; try again in a moment.',
    sendTeam: 'Send to the team',
    noThanks: 'No thanks',
    teamTitle: 'Message the team',
    teamAsk: 'Sure. In a sentence or two, what were you trying to do?',
    teamAskDirect: 'You’re writing to the team. In a sentence or two, what were you trying to do, and what happened?',
    teamPlaceholder: 'Type your message…',
    teamSent: 'Sent to the team.',
    teamReplyTo: 'They’ll reply to',
    teamNoEmail: 'Your login has no email address, so add how to reach you.',
    teamIncluded: 'I’ve included this conversation, so you won’t need to explain it again.',
    teamAccount: 'Your account details are included.',
    teamFailed: 'Couldn’t send it just now. Please try again in a moment.',
    askInstead: 'Ask the assistant instead',
  };

  const STYLE = `
    :host { --accent: #0F766E; --line: #D6D5D4; color: #363636; font-family: Roboto, system-ui, sans-serif; }
    * { box-sizing: border-box; }
    aside { position: fixed; top: var(--lpms-assistant-top, 0); right: 0; bottom: 0; width: 360px; max-width: 100vw; background: #FFF;
      border-left: 1px solid var(--line); display: flex; flex-direction: column; z-index: 1000; transform: translateX(100%); visibility: hidden; }
    :host([open]) aside { transform: none; visibility: visible; }
    .scrim { display: none; }
    @media (prefers-reduced-motion: no-preference) { aside { transition: transform .2s ease-out, visibility .2s; } }
    @media (max-width: 1099px) { :host([open]) .scrim { display: block; position: fixed; inset: 0; background: rgba(20,27,52,.25); z-index: 999; } }
    @media (max-width: 699px) { aside { top: auto; left: 0; width: 100%; height: 85vh; border-left: 0; border-radius: 14px 14px 0 0; transform: translateY(100%); } }
    header { display: flex; align-items: center; gap: 8px; padding: 16px 18px; border-bottom: 1px solid var(--line); }
    .title { flex: 1; font-size: 16px; font-weight: 700; }
    button { font: inherit; cursor: pointer; }
    button:disabled { cursor: default; }
    :focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }
    .close { border: 0; background: none; padding: 4px 8px; border-radius: 4px; color: #505A5F; font-size: 20px; line-height: 1; }
    .close:hover { background: #F0F9F6; }
    .log { flex: 1; overflow-y: auto; padding: 18px; display: flex; flex-direction: column; gap: 14px; font-size: 14px; line-height: 1.5; }
    .log.direct-view > :not(.direct), .log:not(.direct-view) > .direct { display: none; }
    .intro { color: #505A5F; }
    .me { align-self: flex-end; max-width: 85%; background: var(--accent); color: #FFF; padding: 10px 12px; border-radius: 10px 10px 2px 10px;
      white-space: pre-wrap; overflow-wrap: anywhere; }
    .ai { align-self: flex-start; max-width: 92%; background: #EEF4F4; border-radius: 10px 10px 10px 2px; padding: 10px 12px;
      display: flex; flex-direction: column; gap: 6px; overflow-wrap: anywhere; }
    .ai p, .ai ul { margin: 0; } .ai ul { padding-left: 20px; }
    .ai a { align-self: flex-start; font-size: 13px; color: var(--accent); text-decoration: underline; }
    .small, .status { font-size: 12px; color: #505A5F; }
    .error { align-self: flex-start; max-width: 92%; color: #8A5A00; background: #FFF6E0; border-radius: 10px 10px 10px 2px; padding: 10px 12px; }
    .pills { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 4px; }
    .pills button { font-size: 13px; border: 1px solid var(--accent); border-radius: 999px; padding: 6px 14px; background: #FFF; color: var(--accent); }
    .pills .yes { font-weight: 500; background: #136B66; border-color: #136B66; color: #FFF; }
    .ask-instead { align-self: flex-start; border: 0; background: none; padding: 4px 2px; font-size: 13px; color: var(--accent); text-decoration: underline; }
    form { border-top: 1px solid var(--line); padding: 14px 18px; display: flex; gap: 8px; }
    textarea { flex: 1; resize: none; min-height: 42px; max-height: 120px; border: 1px solid #505A5F; border-radius: 4px; padding: 10px 12px;
      font: inherit; font-size: 14px; color: inherit; }
    .send { border: 0; border-radius: 4px; background: var(--accent); color: #FFF; padding: 0 14px; font-size: 14px; }
    .send:disabled { opacity: .5; }
  `;

  /** A page inside the console: no web address. */
  const SAFE_PAGE = /^\/[A-Za-z0-9_-]+(\/[A-Za-z0-9_-]+)*$/;

  const safe = (s) => String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');

  /** The answer's text as safe HTML: paragraphs, "- " lists and **bold**. */
  function render(text) {
    const inline = (s) => safe(s).replace(/\*\*(.+?)\*\*/g, '<b>$1</b>');
    return text.trim().split(/\n{2,}/).map((block) => {
      const lines = block.split('\n');
      return lines.every((l) => /^\s*[-*•]\s+/.test(l))
        ? `<ul>${lines.map((l) => `<li>${inline(l.replace(/^\s*[-*•]\s+/, ''))}</li>`).join('')}</ul>`
        : `<p>${lines.map(inline).join('<br>')}</p>`;
    }).join('');
  }

  /** While words arrive: hides Claude's closing lines, which are for the backend ("Based on: ...", "[offer: team]"). */
  const visible = (words) => words.replace(/(^|\n)\s*\**\s*(based on|not looked at)\s*\**\s*:[\s\S]*$/i, '')
    .replace(/\[offer:\s*team\]/gi, '').replace(/\[[a-z: ]*$/i, '');

  class LpmsAssistant extends HTMLElement {
    constructor() {
      super();
      this.getToken = null;
      this.chat = null;          // the chat's id, once started
      this.busy = false;         // an answer is being written
      this.teamBusy = false;     // a message to the team is being sent
      this.toTeam = false;       // the next message goes to the team, not to the assistant
      this.direct = false;       // opened with "Reach out to us"
      this.askDraft = '';
      this.teamDraft = '';
      this.root = this.attachShadow({ mode: 'open' });
    }

    connectedCallback() {
      if (this.log) return;
      this.root.innerHTML = `<style>${STYLE}</style>
        <div class="scrim"></div>
        <aside role="complementary">
          <header><div class="title"></div><button class="close" type="button" aria-label="${TEXT.close}">×</button></header>
          <div class="log" role="log" aria-live="polite"><div class="intro">${TEXT.intro}</div></div>
          <form><textarea rows="1" maxlength="4000"></textarea><button class="send" type="submit">${TEXT.send}</button></form>
        </aside>`;
      this.log = this.root.querySelector('.log');
      this.input = this.root.querySelector('textarea');
      this.askMode();
      this.root.querySelector('.close').addEventListener('click', () => this.close());
      this.root.querySelector('.scrim').addEventListener('click', () => this.close());
      this.root.querySelector('form').addEventListener('submit', (e) => { e.preventDefault(); this.submit(); });
      this.root.addEventListener('keydown', (e) => { if (e.key === 'Escape') this.close(); });
      this.input.addEventListener('keydown', (e) => {
        if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) { e.preventDefault(); this.submit(); }
      });
      this.input.addEventListener('input', () => this.fitInput());
    }

    // ---------- open and close ----------

    get isOpen() { return this.hasAttribute('open'); }

    /** Help -> "Ask the assistant". */
    open() {
      if (this.toTeam) this.askMode();
      this.show(true);
    }

    close() { this.show(false); }

    show(open) {
      if (open === this.isOpen) return;
      if (open) this.openedFrom = document.activeElement;
      this.toggleAttribute('open', open);
      this.makeRoom();
      if (open) setTimeout(() => this.input.focus(), 50);
      else this.openedFrom?.focus?.();
      this.dispatchEvent(new CustomEvent('lpms-assistant-toggle', { detail: { open }, bubbles: true }));
    }

    /** On wide screens the page makes room; on narrow ones the panel lies over it. */
    makeRoom() {
      const wide = window.matchMedia('(min-width: 1100px)').matches;
      document.documentElement.style.setProperty('--lpms-assistant-width', this.isOpen && wide ? '360px' : '0px');
    }

    // ---------- asking the assistant ----------

    async ask(text) {
      this.busy = true;
      this.refresh();
      this.add('me').textContent = text;
      const status = this.add('status');
      status.textContent = TEXT.reading;
      let bubble = null;
      let words = '';
      const onWords = (more) => {
        words += more;
        if (!visible(words).trim()) return;
        status.remove();
        bubble ??= this.add('ai');
        bubble.innerHTML = render(visible(words));
        this.log.scrollTop = this.log.scrollHeight;
      };
      try {
        let answer;
        try {
          answer = await this.stream(text, onWords);
        } catch (e) {
          // The chat is gone (old chats are deleted): start a new one, once.
          if (e.status !== 404) throw e;
          this.chat = null;
          answer = await this.stream(text, onWords);
        }
        status.remove();
        bubble ??= this.add('ai');
        bubble.innerHTML = render(answer.text);
        if (answer.personalDetailsRemoved) {
          const note = this.add('status');
          note.textContent = TEXT.removed;
          bubble.before(note);
        }
        answer.links.forEach((link) => this.addLink(bubble, link));
        if (answer.offerTeam) this.addTeamOffer(bubble);
        this.log.scrollTop = this.log.scrollHeight;
      } catch (e) {
        status.remove();
        this.add('error').textContent = e.status === 401 || e.status === 403 ? TEXT.notAvailable
          : e.status === 429 || e.status === 409 ? e.message : TEXT.failed;
      } finally {
        this.busy = false;
        this.refresh();
        this.input.focus();
      }
    }

    /** "Open Users & Access". The page comes from LnP's menu, never from the AI's words. */
    addLink(bubble, { name, page }) {
      if (!SAFE_PAGE.test(page)) return;
      const link = document.createElement('a');
      link.href = (this.getAttribute('console-base') || '') + page;
      link.textContent = `${TEXT.open} ${name}`;
      link.addEventListener('click', (e) => {
        const event = new CustomEvent('lpms-assistant-open', { detail: { page, name }, bubbles: true, cancelable: true });
        if (!this.dispatchEvent(event)) e.preventDefault();
      });
      bubble.append(link);
    }

    /** "Send to the team" / "No thanks". Nothing is sent without a click. */
    addTeamOffer(bubble) {
      const pills = document.createElement('div');
      pills.className = 'pills';
      pills.innerHTML = `<button type="button" class="yes">${TEXT.sendTeam}</button><button type="button">${TEXT.noThanks}</button>`;
      const [yes, no] = pills.children;
      const settle = () => { yes.disabled = no.disabled = true; };
      no.addEventListener('click', settle);
      yes.addEventListener('click', () => {
        settle();
        this.add('me').textContent = TEXT.sendTeam;
        this.add('ai').textContent = TEXT.teamAsk;
        this.teamMode();
      });
      bubble.append(pills);
    }

    // ---------- messaging the team ----------

    /** Help -> "Reach out to us". The chat with the assistant is kept, out of sight, until the admin goes back to it. */
    messageTeam() {
      this.show(true);
      this.log.querySelectorAll('.direct').forEach((n) => n.remove());
      if (!this.direct) {
        this.askDraft = this.toTeam ? '' : this.input.value;
        this.input.value = this.teamDraft;
        this.direct = true;
        this.log.classList.add('direct-view');
      }
      this.setTitle(TEXT.teamTitle);
      const hello = this.add('ai direct');
      hello.innerHTML = `<span>${TEXT.teamAskDirect}</span><span class="small"></span>`;
      this.loginEmail().then((email) => {
        hello.querySelector('.small').textContent = `${email ? `${TEXT.teamReplyTo} ${email}.` : TEXT.teamNoEmail} ${TEXT.teamAccount}`;
      });
      this.addAskInstead();
      this.teamMode();
    }

    /** Goes to the team by email, never to the AI. The chat goes with it, unless the admin came from "Reach out to us". */
    async tellTeam(text) {
      const direct = this.direct;
      const where = direct ? ' direct' : '';
      const stillHere = () => this.toTeam && this.direct === direct;
      this.teamBusy = true;
      this.refresh();
      const mine = this.add('me' + where);
      mine.textContent = text;
      try {
        const sent = await (await this.post('/reach-out', { text, chat: direct ? null : this.chat })).json();
        const rest = `${sent.replyTo ? `${TEXT.teamReplyTo} ${sent.replyTo}.` : TEXT.teamNoEmail} ${sent.chatIncluded ? TEXT.teamIncluded : TEXT.teamAccount}`;
        this.add('ai' + where).innerHTML = `<span><b>${TEXT.teamSent}</b> ${safe(rest)}</span>`;
        if (!direct && stillHere()) this.askMode();
      } catch (e) {
        // Not sent: the text goes back where it was typed.
        mine.remove();
        if (stillHere()) this.input.value = text;
        else if (direct) this.teamDraft = text;
        this.add('error' + (stillHere() ? where : '')).textContent = e.status && e.status !== 500 ? e.message : TEXT.teamFailed;
      } finally {
        this.teamBusy = false;
        this.refresh();
        this.addAskInstead();
        this.input.focus();
      }
    }

    /** The way back from "Reach out to us", always the last line there. */
    addAskInstead() {
      if (!this.direct) return;
      this.log.querySelector('.ask-instead')?.remove();
      const back = document.createElement('button');
      back.type = 'button';
      back.className = 'ask-instead direct';
      back.textContent = TEXT.askInstead;
      back.addEventListener('click', () => { this.askMode(); this.input.focus(); });
      this.log.append(back);
      this.log.scrollTop = this.log.scrollHeight;
    }

    /** Only to show where the team will reply. The backend reads the address from the login itself. */
    async loginEmail() {
      try {
        const part = (await this.getToken()).split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
        const bytes = Uint8Array.from(atob(part), (c) => c.charCodeAt(0));
        return JSON.parse(new TextDecoder().decode(bytes)).email || null;
      } catch {
        return null;
      }
    }

    // ---------- the text box ----------

    submit() {
      const text = this.input.value.trim();
      if (!text || (this.toTeam ? this.teamBusy : this.busy)) return;
      this.input.value = '';
      this.fitInput();
      if (this.toTeam) this.tellTeam(text);
      else this.ask(text);
    }

    /** The text box asks the assistant. */
    askMode() {
      if (this.direct) {
        // Each side keeps its own half-typed text, so a message for the team never ends up in front of the AI.
        this.teamDraft = this.input.value;
        this.input.value = this.askDraft;
        this.direct = false;
        this.log.classList.remove('direct-view');
      }
      this.toTeam = false;
      this.setTitle(TEXT.title);
      this.setInput(TEXT.ask);
    }

    /** The text box writes to the team. */
    teamMode() {
      this.toTeam = true;
      this.setInput(TEXT.teamPlaceholder);
      this.input.focus();
    }

    setInput(label) {
      this.input.placeholder = label;
      this.input.setAttribute('aria-label', label);
      this.refresh();
    }

    setTitle(title) {
      this.root.querySelector('.title').textContent = title;
      this.root.querySelector('aside').setAttribute('aria-label', title);
    }

    refresh() {
      this.root.querySelector('.send').disabled = this.toTeam ? this.teamBusy : this.busy;
    }

    fitInput() {
      this.input.style.height = 'auto';
      this.input.style.height = this.input.value ? Math.min(this.input.scrollHeight + 2, 120) + 'px' : 'auto';
    }

    add(cls) {
      const node = document.createElement('div');
      node.className = cls;
      this.log.append(node);
      setTimeout(() => { this.log.scrollTop = this.log.scrollHeight; });
      return node;
    }

    // ---------- the three backend calls (api/openapi.yaml) ----------

    async post(path, body) {
      const api = (this.getAttribute('api') || '/lpms-assistant').replace(/\/+$/, '');
      const res = await fetch(api + path, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + await this.getToken() },
        body: JSON.stringify(body),
      });
      if (!res.ok) {
        const { error } = await res.json().catch(() => ({}));
        throw Object.assign(new Error(error || TEXT.failed), { status: res.status });
      }
      return res;
    }

    /** Asks a question; onWords gets the words as they are written. Returns the finished answer. */
    async stream(text, onWords) {
      this.chat ??= (await (await this.post('/chats', {})).json()).id;
      const res = await this.post(`/chats/${this.chat}/messages`, { text });
      const reader = res.body.pipeThrough(new TextDecoderStream()).getReader();
      let buffer = '';
      for (;;) {
        const { value, done } = await reader.read();
        if (done) throw new Error('The answer stopped early.');
        buffer += value;
        let end;
        while ((end = buffer.indexOf('\n\n')) >= 0) {
          const block = buffer.slice(0, end);
          buffer = buffer.slice(end + 2);
          const event = block.match(/^event:(.*)$/m)?.[1].trim();
          const data = block.match(/^data:(.*)$/m)?.[1];
          if (!event || !data) continue;
          const parsed = JSON.parse(data);
          if (event === 'text') onWords(parsed.text);
          if (event === 'done') return parsed;
          if (event === 'error') throw new Error(parsed.error);
        }
      }
    }
  }

  customElements.define('lpms-assistant', LpmsAssistant);
  window.addEventListener('resize', () => document.querySelectorAll('lpms-assistant').forEach((el) => el.makeRoom()));
})();
