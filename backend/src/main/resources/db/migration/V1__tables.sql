-- One chat of one admin.
create table chat (
    id         varchar(36)  primary key,
    account    varchar(100) not null,
    person     varchar(255) not null,
    created_at timestamptz  not null,
    last_at    timestamptz  not null,
    -- Set while an answer is being written, so two answers never mix in one chat.
    busy_until timestamptz
);
create index chat_last_at on chat (last_at);

-- Its messages, exactly as sent to and received from Claude (personal details already taken out).
create table chat_message (
    chat_id    varchar(36) not null references chat (id) on delete cascade,
    seq        integer     not null,
    message    text        not null,
    primary key (chat_id, seq)
);

-- Application numbers an admin typed. Claude only ever sees the stand-in (ref-1, ref-2).
create table chat_number (
    chat_id    varchar(36)  not null references chat (id) on delete cascade,
    stand_in   varchar(20)  not null,
    number     varchar(200) not null,
    primary key (chat_id, stand_in)
);

-- Tokens used, per call to Claude: for cost and the daily limit. No person and no content.
create table token_use (
    id            bigserial    primary key,
    account       varchar(100) not null,
    input_tokens  bigint       not null,
    output_tokens bigint       not null,
    cached_tokens bigint       not null,
    created_at    timestamptz  not null
);
create index token_use_account on token_use (account, created_at);

-- "Reach out to us" messages. Saved before mailing, so none is lost if the mail fails.
create table team_message (
    id           bigserial    primary key,
    account      varchar(100) not null,
    person       varchar(255) not null,
    reply_to     varchar(320),
    message      text         not null,
    conversation text,
    created_at   timestamptz  not null,
    mailed_at    timestamptz
);
create index team_message_person on team_message (person, created_at);
