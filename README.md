# Mini Unix Shell

A Unix-like command-line shell built in Java that supports command execution, built-in commands, pipes, I/O redirection, and process management.

## Features

### Built-in Commands

* `pwd`
* `cd`
* `echo`
* `type`
* `exit`
* `jobs`

### Shell Functionality

* External command execution
* Command pipelines (`|`)
* Output redirection (`>`)
* Environment and path resolution
* Process management
* Modular parser and execution engine

## Tech Stack

* Java 21
* Maven

## Project Structure

```text
src/
├── builtins/
├── core/
├── models/
├── parser/
└── Main.java
```

## Build

```bash
mvn clean compile
```

## Run

```bash
java -cp target/classes shell.Main
```

## Example Usage

```bash
$ echo hello
hello

$ pwd
/Users/user/Desktop/OS-PROJECT

$ echo hello | wc -c
6

$ echo hello > out.txt

$ cat out.txt
hello
```

## Learning Outcomes

This project was built to gain hands-on experience with:

* Operating System concepts
* Shell architecture
* Command parsing
* Process execution
* I/O redirection
* Inter-process communication using pipes

## Future Improvements

* Input redirection (`<`)
* Multiple chained pipes
* Background jobs (`&`)
* Command history
* Environment variables
* Automated unit testing

```
```
