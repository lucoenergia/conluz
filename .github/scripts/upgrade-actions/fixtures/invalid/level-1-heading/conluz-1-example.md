---
kind: action
phase: pre
required: true
title: Set the new mandatory variable CONLUZ_EXAMPLE
issue: lucoenergia/conluz#1
---

# Set the variable

## Why

The backend refuses to start without it.

## Steps

1. Add `CONLUZ_EXAMPLE=<value>` to `<your env file>`.

## How to check

The backend starts.
