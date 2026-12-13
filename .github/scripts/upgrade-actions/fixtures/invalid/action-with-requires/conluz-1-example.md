---
kind: action
phase: pre
required: true
title: Set the new mandatory variable CONLUZ_EXAMPLE
requires: conluz-web>=1.0.5
issue: lucoenergia/conluz#1
---

## Why

The backend refuses to start without it.

## Steps

1. Add `CONLUZ_EXAMPLE=<value>` to `<your env file>`.

## How to check

The backend starts.
